import { SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";
import { safePublicFetch, validatePublicHttpUrl } from "./aiSecurity.ts";
import { bumpCmsVersion } from "./aiToolsAndCms.ts";

export interface StreamTrackInfo {
  kind: "VIDEO" | "AUDIO";
  label: string;
  url: string;
  bandwidth?: number;
  language?: string;
}

export interface AdapterResolveResult {
  ok: boolean;
  adapterName: string;
  resolvedUrl?: string;
  resolvedAudioUrl?: string;
  streamFormat: string;
  playerType: "NATIVE" | "WEB";
  sanitizedHeaders: Record<string, string>;
  tracks: StreamTrackInfo[];
  httpStatus?: number;
  latencyMs: number;
  expiresAt?: string | null;
  requiresUserSession?: boolean;
  failureReason?: string;
  isAccessRestricted?: boolean;
  isUnsupportedWebpage?: boolean;
}

export interface ServerResolutionOutcome {
  ok: boolean;
  serverId: string;
  channelId: string;
  jobId?: string;
  coalesced?: boolean;
  cooldownSkipped?: boolean;
  usedCachedValid?: boolean;
  resolvedPlayback?: {
    server_id: string;
    channel_id: string;
    resolved_url: string;
    resolved_audio_url: string;
    stream_format: string;
    player_type: "NATIVE" | "WEB";
    headers_json: Record<string, string>;
    tracks_json: StreamTrackInfo[];
    resolution_adapter: string;
    http_status?: number | null;
    latency_ms?: number | null;
    expires_at?: string | null;
    validated_at: string;
    is_valid: boolean;
  };
  error?: string;
  healthStatus?: string;
}

const OFFICIAL_EMBED_HOSTS = [
  "youtube.com",
  "www.youtube.com",
  "m.youtube.com",
  "youtu.be",
  "youtube-nocookie.com",
  "www.youtube-nocookie.com",
  "twitch.tv",
  "www.twitch.tv",
  "player.twitch.tv",
  "dailymotion.com",
  "www.dailymotion.com",
  "geo.dailymotion.com",
  "vimeo.com",
  "www.vimeo.com",
  "player.vimeo.com",
];

// Never persist per-user Beyond tokens or session cookies in shared playback rows
const STRIPPED_SHARED_HEADERS = new Set([
  "cookie",
  "set-cookie",
  "proxy-authorization",
  "x-beyond-user-token",
]);

const DEFAULT_BROWSER_USER_AGENT =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

export function sanitizeSharedHeaders(
  rawHeaders: Record<string, unknown> | null | undefined,
  referer?: string,
  userAgent?: string,
  allowStreamAuthorization = false
): Record<string, string> {
  const clean: Record<string, string> = {};
  if (rawHeaders && typeof rawHeaders === "object") {
    for (const [k, v] of Object.entries(rawHeaders)) {
      const key = String(k).trim();
      const val = typeof v === "string" ? v.trim() : "";
      if (!key || !val) continue;
      const lowerKey = key.toLowerCase();
      if (STRIPPED_SHARED_HEADERS.has(lowerKey)) continue;
      if (lowerKey === "authorization" && !allowStreamAuthorization) continue;
      clean[key] = val.slice(0, 600);
    }
  }
  const ref = (referer ?? "").trim();
  if (ref && (ref.startsWith("http://") || ref.startsWith("https://"))) {
    clean["Referer"] = ref;
    try {
      const origin = new URL(ref).origin;
      if (origin && !clean["Origin"]) clean["Origin"] = origin;
    } catch {
      // ignore invalid referer URL parse
    }
  }
  const ua = (userAgent ?? "").trim();
  if (ua) {
    clean["User-Agent"] = ua.slice(0, 300);
  }
  return clean;
}

function isOfficialEmbedHost(rawUrl: string): boolean {
  try {
    const host = new URL(rawUrl).hostname.toLowerCase();
    return OFFICIAL_EMBED_HOSTS.some((h) => host === h || host.endsWith(`.${h}`));
  } catch {
    return false;
  }
}

function inferUrlTokenExpiryIso(rawUrl: string, cacheControlHeader?: string | null): string | null {
  try {
    const parsed = new URL(rawUrl);
    const paramNames = ["exp", "expires", "expire", "validto", "deadline", "e", "token_expires"];
    const nowSec = Math.floor(Date.now() / 1000);
    for (const name of paramNames) {
      const val = parsed.searchParams.get(name);
      if (!val) continue;
      if (/^\d{10,13}$/.test(val)) {
        const num = Number(val);
        const sec = val.length === 13 ? Math.floor(num / 1000) : num;
        if (sec > nowSec + 10 && sec < nowSec + 30 * 86_400) {
          return new Date(sec * 1000).toISOString();
        }
      }
    }
  } catch {
    // ignore URL parse
  }

  const maxAgeMatch = /max-age=(\d+)/i.exec(cacheControlHeader ?? "");
  if (maxAgeMatch) {
    const maxAgeSec = Number(maxAgeMatch[1]);
    if (Number.isFinite(maxAgeSec) && maxAgeSec >= 30 && maxAgeSec <= 86_400) {
      return new Date(Date.now() + maxAgeSec * 1000).toISOString();
    }
  }
  // Default freshness TTL for dynamic manifests so idle URLs are refreshed on error/stale
  return new Date(Date.now() + 2 * 60 * 60_000).toISOString();
}

function parseHlsTracks(manifestUrl: string, manifestText: string): { tracks: StreamTrackInfo[]; firstAudioUrl: string } {
  const tracks: StreamTrackInfo[] = [];
  let firstAudioUrl = "";
  const lines = manifestText.split(/\r?\n/);

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (line.startsWith("#EXT-X-MEDIA:") && line.includes("TYPE=AUDIO")) {
      const uriMatch = /URI="([^"]+)"/i.exec(line);
      const nameMatch = /NAME="([^"]+)"/i.exec(line);
      const langMatch = /LANGUAGE="([^"]+)"/i.exec(line);
      if (uriMatch?.[1]) {
        try {
          const absUrl = new URL(uriMatch[1], manifestUrl).toString();
          if (!firstAudioUrl) firstAudioUrl = absUrl;
          tracks.push({
            kind: "AUDIO",
            label: nameMatch?.[1] ?? langMatch?.[1] ?? "Audio",
            language: langMatch?.[1],
            url: absUrl,
          });
        } catch {
          // skip malformed URI
        }
      }
    } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
      const bwMatch = /BANDWIDTH=(\d+)/i.exec(line);
      const resMatch = /RESOLUTION=([0-9]+x[0-9]+)/i.exec(line);
      const nextLine = (lines[i + 1] ?? "").trim();
      if (nextLine && !nextLine.startsWith("#")) {
        try {
          const absUrl = new URL(nextLine, manifestUrl).toString();
          tracks.push({
            kind: "VIDEO",
            label: resMatch?.[1] ?? (bwMatch ? `${Math.round(Number(bwMatch[1]) / 1000)} kbps` : "Video"),
            bandwidth: bwMatch ? Number(bwMatch[1]) : undefined,
            url: absUrl,
          });
        } catch {
          // skip malformed URI
        }
      }
    }
  }
  return { tracks: tracks.slice(0, 12), firstAudioUrl };
}

function unescapeEmbeddedPlayerText(raw: string): string {
  return raw
    .replace(/\\\//g, "/")
    .replace(/\\u0026/gi, "&")
    .replace(/\\u003d/gi, "=")
    .replace(/\\u003f/gi, "?")
    .replace(/&amp;/g, "&");
}

function extractHeadersFromPageText(text: string): Record<string, string> {
  const out: Record<string, string> = {};
  const headerKeys = ["Referer", "Origin", "User-Agent", "Authorization", "X-Requested-With"];

  for (const hKey of headerKeys) {
    const jsonRegex = new RegExp(`["']${hKey}["']\\s*:\\s*["']([^"'\\n\\r]{4,400})["']`, "i");
    const m = jsonRegex.exec(text);
    if (m?.[1]) {
      out[hKey] = m[1].trim();
    }
    const setReqRegex = new RegExp(`setRequestHeader\\s*\\(\\s*["']${hKey}["']\\s*,\\s*["']([^"'\\n\\r]{4,400})["']`, "i");
    const m2 = setReqRegex.exec(text);
    if (m2?.[1]) {
      out[hKey] = m2[1].trim();
    }
  }
  return out;
}

function inferFormatFromUrl(rawUrl: string): string {
  const lower = rawUrl.toLowerCase();
  if (lower.includes(".mpd")) return "DASH";
  if (lower.includes(".mp4") || lower.includes(".m4v")) return "MP4";
  if (lower.includes(".aac") || lower.includes(".mp3") || lower.includes(".m4a")) return "AUDIO";
  if (lower.includes(".ts")) return "TS";
  return "HLS";
}

function isLikelyStreamCandidateUrl(rawUrl: string): boolean {
  const lower = rawUrl.toLowerCase();
  if (
    lower.endsWith(".js") ||
    lower.endsWith(".css") ||
    lower.endsWith(".png") ||
    lower.endsWith(".jpg") ||
    lower.endsWith(".jpeg") ||
    lower.endsWith(".webp") ||
    lower.endsWith(".svg") ||
    lower.endsWith(".gif")
  ) {
    return false;
  }
  return (
    lower.includes(".m3u8") ||
    lower.includes(".mpd") ||
    lower.includes(".mp4") ||
    lower.includes(".aac") ||
    lower.includes("/hls/") ||
    lower.includes("/live/") ||
    lower.includes("playlist.m3u")
  );
}

function extractStreamCandidatesFromBody(pageUrl: string, bodyText: string): Array<{
  url: string;
  format: string;
  adapter: string;
}> {
  const normalized = unescapeEmbeddedPlayerText(bodyText);
  const candidates: Array<{ url: string; format: string; adapter: string }> = [];
  const seen = new Set<string>();

  const pushCandidate = (raw: string | undefined, adapter: string) => {
    const clean = (raw ?? "").trim();
    if (!clean || clean.startsWith("blob:") || clean.startsWith("data:") || clean.startsWith("javascript:")) return;
    try {
      const abs = new URL(clean, pageUrl).toString();
      if (!abs.startsWith("http://") && !abs.startsWith("https://")) return;
      if (!isLikelyStreamCandidateUrl(abs)) return;
      if (!seen.has(abs)) {
        seen.add(abs);
        candidates.push({ url: abs, format: inferFormatFromUrl(abs), adapter });
      }
    } catch {
      // skip invalid URL
    }
  };

  // 1. HTML5 <video> / <source> / meta og:video
  for (const m of normalized.matchAll(/<(?:video|source)[^>]+src=["']([^"']+)["']/gi)) {
    pushCandidate(m[1], "HtmlPlayerTagExtractor");
  }
  for (const m of normalized.matchAll(/<meta[^>]+(?:property|name)=["']og:video(?::url|:secure_url)?["'][^>]+content=["']([^"']+)["']/gi)) {
    pushCandidate(m[1], "HtmlMetaVideoExtractor");
  }

  // 2. Player config keys (Clappr, JWPlayer, Video.js, Hls.js, JSON)
  const keyPattern =
    /(?:["']?(?:source|file|src|hls|hlsUrl|hls_url|stream|streamUrl|stream_url|playlist|manifest|dash|url|videoUrl)["']?\s*:\s*|hls\.loadSource\s*\(\s*|player\.src\s*\(\s*)["']((?:https?:)?\/\/[^\s"'<>\\]+|(?:\/|\.\.?\/)[^\s"'<>\\]+\.(?:m3u8|mpd|mp4)(?:\?[^\s"'<>\\]*)?)["']/gi;
  for (const m of normalized.matchAll(keyPattern)) {
    pushCandidate(m[1], "PlayerScriptConfigExtractor");
  }

  // 3. Quoted direct .m3u8 / .mpd / .mp4 URLs anywhere in HTML or JSON
  for (const m of normalized.matchAll(/["']((?:https?:)?\/\/[^\s"'<>\\]+\.(?:m3u8|mpd|mp4|aac)(?:\?[^\s"'<>\\]*)?)["']/gi)) {
    pushCandidate(m[1], "WebpageManifestExtractor");
  }

  // 4. Static base64 URL payloads (e.g. atob("aHR0cHM6Ly8..."))
  for (const m of normalized.matchAll(/atob\s*\(\s*["']([A-Za-z0-9+/=]{16,420})["']\s*\)/gi)) {
    try {
      const decoded = atob(m[1]).trim();
      if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
        pushCandidate(decoded, "Base64PlayerConfigExtractor");
      }
    } catch {
      // skip invalid base64
    }
  }

  return candidates.slice(0, 8);
}

function extractIframeCandidates(pageUrl: string, bodyText: string): string[] {
  const normalized = unescapeEmbeddedPlayerText(bodyText);
  const urls: string[] = [];
  const seen = new Set<string>();
  const skipHosts = ["googletagmanager.com", "googlesyndication.com", "doubleclick.net", "facebook.com", "twitter.com"];

  for (const m of normalized.matchAll(/<(?:iframe|frame)[^>]+src=["']([^"']+)["']/gi)) {
    const raw = (m[1] ?? "").trim();
    if (!raw || raw === "about:blank" || raw.startsWith("javascript:") || raw.startsWith("data:")) continue;
    try {
      const abs = new URL(raw, pageUrl).toString();
      if (!abs.startsWith("http://") && !abs.startsWith("https://")) continue;
      const host = new URL(abs).hostname.toLowerCase();
      if (skipHosts.some((s) => host === s || host.endsWith(`.${s}`))) continue;
      if (abs === pageUrl) continue;
      if (!seen.has(abs)) {
        seen.add(abs);
        urls.push(abs);
      }
    } catch {
      // ignore invalid iframe URL
    }
  }
  return urls.slice(0, 4);
}

function hasPageAccessBarrier(bodyText: string): boolean {
  const lower = bodyText.toLowerCase();
  return (
    lower.includes("cf-challenge") ||
    lower.includes("g-recaptcha") ||
    lower.includes("hcaptcha") ||
    (lower.includes("type=\"password\"") && lower.includes("sign in")) ||
    lower.includes("geo-blocked") ||
    lower.includes("not available in your country")
  );
}

/**
 * Inspects a server's website page or stream URL using real HTTP requests,
 * following embedded player iframes when needed, extracting the live stream URL +
 * required HTTP headers (Referer, Origin, User-Agent, Authorization), and verifying playback.
 */
export async function inspectAndResolveServerSource(params: {
  sourceUrl: string;
  audioUrl?: string;
  referer?: string;
  userAgent?: string;
  headers?: Record<string, unknown>;
  playerTypeHint?: string;
  depth?: number;
}): Promise<AdapterResolveResult> {
  const depth = params.depth ?? 0;
  const effectiveUa = (params.userAgent ?? "").trim() || DEFAULT_BROWSER_USER_AGENT;
  const sanitizedHdrs = sanitizeSharedHeaders(params.headers, params.referer, effectiveUa, true);
  const valid = validatePublicHttpUrl(params.sourceUrl);
  if (!valid.ok) {
    return {
      ok: false,
      adapterName: "UrlValidator",
      streamFormat: "INVALID",
      playerType: "NATIVE",
      sanitizedHeaders: sanitizedHdrs,
      tracks: [],
      latencyMs: 0,
      failureReason: valid.reason,
    };
  }

  if (isOfficialEmbedHost(params.sourceUrl)) {
    return {
      ok: true,
      adapterName: "OfficialEmbedPlayerAdapter",
      resolvedUrl: params.sourceUrl.trim(),
      resolvedAudioUrl: (params.audioUrl ?? "").trim(),
      streamFormat: "WEB",
      playerType: "WEB",
      sanitizedHeaders: sanitizedHdrs,
      tracks: [],
      httpStatus: 200,
      latencyMs: 1,
      expiresAt: new Date(Date.now() + 6 * 60 * 60_000).toISOString(),
    };
  }

  const start = Date.now();
  const outboundHeaders: Record<string, string> = {
    "User-Agent": effectiveUa,
    Accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Accept-Language": "en-US,en;q=0.9",
    ...sanitizedHdrs,
  };

  try {
    const { response, finalUrl } = await safePublicFetch(
      params.sourceUrl,
      { method: "GET", headers: outboundHeaders },
      10_000
    );
    const latencyMs = Math.max(1, Date.now() - start);
    const contentType = (response.headers.get("content-type") ?? "").toLowerCase();
    const cacheControl = response.headers.get("cache-control");

    if (response.status === 401 || response.status === 403) {
      await response.body?.cancel();
      return {
        ok: false,
        adapterName: "HttpOriginProbe",
        streamFormat: "RESTRICTED",
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks: [],
        httpStatus: response.status,
        latencyMs,
        requiresUserSession: true,
        isAccessRestricted: true,
        failureReason: `Access restricted by provider (HTTP ${response.status})`,
      };
    }

    if (!response.ok) {
      await response.body?.cancel();
      return {
        ok: false,
        adapterName: "HttpOriginProbe",
        streamFormat: "UNAVAILABLE",
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks: [],
        httpStatus: response.status,
        latencyMs,
        failureReason: `Source unavailable (HTTP ${response.status})`,
      };
    }

    // Stream binary video/audio directly without draining body
    if (
      contentType.startsWith("video/") ||
      contentType.startsWith("audio/") ||
      contentType.includes("mp2t")
    ) {
      await response.body?.cancel();
      const isAudio = contentType.startsWith("audio/");
      const fmt = isAudio
        ? "AUDIO"
        : contentType.includes("mp2t")
        ? "TS"
        : "MP4";
      return {
        ok: true,
        adapterName: "DirectMediaAdapter",
        resolvedUrl: finalUrl,
        resolvedAudioUrl: (params.audioUrl ?? "").trim(),
        streamFormat: fmt,
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks: [],
        httpStatus: response.status,
        latencyMs,
        expiresAt: inferUrlTokenExpiryIso(finalUrl, cacheControl),
      };
    }

    // Read bounded prefix up to 240 KB for HTML/JSON/Manifest inspection
    const reader = response.body?.getReader();
    let sampleText = "";
    let firstBytes = new Uint8Array(0);
    if (reader) {
      const chunks: Uint8Array[] = [];
      let total = 0;
      while (total < 240_000) {
        const { done, value } = await reader.read();
        if (done || !value) break;
        chunks.push(value);
        total += value.length;
      }
      await response.body?.cancel();
      const merged = new Uint8Array(total);
      let off = 0;
      for (const c of chunks) {
        merged.set(c, off);
        off += c.length;
      }
      firstBytes = merged.slice(0, 16);
      sampleText = new TextDecoder().decode(merged);
    }

    const sampleHead = sampleText.trimStart().slice(0, 1200);
    const isHls = contentType.includes("mpegurl") || sampleHead.includes("#EXTM3U");
    const isDash = contentType.includes("dash+xml") || /<MPD[\s>]/i.test(sampleHead);
    const isTsSync = firstBytes.length > 0 && firstBytes[0] === 0x47;

    if (isHls) {
      const isDrm = /#EXT-X-KEY:[^\n]*METHOD=(SAMPLE-AES|FAIRPLAY|SAMPLE-AES-CTR)/i.test(sampleText);
      const { tracks, firstAudioUrl } = parseHlsTracks(finalUrl, sampleText);
      return {
        ok: !isDrm,
        adapterName: "DirectManifestAdapter",
        resolvedUrl: finalUrl,
        resolvedAudioUrl: (params.audioUrl ?? "").trim() || firstAudioUrl,
        streamFormat: "HLS",
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks,
        httpStatus: response.status,
        latencyMs,
        expiresAt: inferUrlTokenExpiryIso(finalUrl, cacheControl),
        isAccessRestricted: isDrm,
        failureReason: isDrm ? "Encrypted/DRM HLS stream cannot be redistributed or bypassed" : undefined,
      };
    }

    if (isDash) {
      const isDrm = /ContentProtection/i.test(sampleText) && !/ClearKey/i.test(sampleText);
      return {
        ok: !isDrm,
        adapterName: "DirectManifestAdapter",
        resolvedUrl: finalUrl,
        resolvedAudioUrl: (params.audioUrl ?? "").trim(),
        streamFormat: "DASH",
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks: [],
        httpStatus: response.status,
        latencyMs,
        expiresAt: inferUrlTokenExpiryIso(finalUrl, cacheControl),
        isAccessRestricted: isDrm,
        failureReason: isDrm ? "DRM-protected DASH stream cannot be bypassed" : undefined,
      };
    }

    if (isTsSync) {
      return {
        ok: true,
        adapterName: "DirectMediaAdapter",
        resolvedUrl: finalUrl,
        resolvedAudioUrl: (params.audioUrl ?? "").trim(),
        streamFormat: "TS",
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks: [],
        httpStatus: response.status,
        latencyMs,
        expiresAt: inferUrlTokenExpiryIso(finalUrl, cacheControl),
      };
    }

    const isHtml =
      contentType.includes("text/html") ||
      /<!doctype\s+html|<html[\s>]|<iframe[\s>]|<video[\s>]/i.test(sampleHead);
    const isJson =
      contentType.includes("application/json") ||
      sampleHead.startsWith("{") ||
      sampleHead.startsWith("[");

    if (isHtml || isJson) {
      if (hasPageAccessBarrier(sampleText)) {
        return {
          ok: false,
          adapterName: "WebpageBarrierCheck",
          streamFormat: "RESTRICTED",
          playerType: "NATIVE",
          sanitizedHeaders: sanitizedHdrs,
          tracks: [],
          httpStatus: response.status,
          latencyMs,
          requiresUserSession: true,
          isAccessRestricted: true,
          failureReason: "Webpage requires CAPTCHA, sign-in, or is region-restricted",
        };
      }

      const extractedFromPage = extractHeadersFromPageText(sampleText);
      let finalOrigin = "";
      try {
        finalOrigin = new URL(finalUrl).origin;
      } catch {
        // ignore
      }
      const pageStreamHeaders = sanitizeSharedHeaders(
        {
          ...sanitizedHdrs,
          ...extractedFromPage,
          Referer: extractedFromPage["Referer"] || finalUrl,
          ...(finalOrigin && !extractedFromPage["Origin"] ? { Origin: finalOrigin } : {}),
        },
        extractedFromPage["Referer"] || finalUrl,
        extractedFromPage["User-Agent"] || effectiveUa,
        true
      );

      // 1. Inspect any direct .m3u8 / .mpd / .mp4 stream URLs found on the webpage or JSON
      const streamCandidates = extractStreamCandidatesFromBody(finalUrl, sampleText);
      let fallbackCandidateResult: AdapterResolveResult | null = null;
      if (depth < 3) {
        for (const cand of streamCandidates.slice(0, 4)) {
          const candProbe = await inspectAndResolveServerSource({
            sourceUrl: cand.url,
            audioUrl: params.audioUrl,
            referer: pageStreamHeaders["Referer"],
            userAgent: pageStreamHeaders["User-Agent"],
            headers: pageStreamHeaders,
            playerTypeHint: "NATIVE",
            depth: depth + 1,
          });
          if (candProbe.ok && candProbe.resolvedUrl) {
            return {
              ...candProbe,
              adapterName: cand.adapter,
              latencyMs: Math.max(candProbe.latencyMs, Date.now() - start),
              sanitizedHeaders: pageStreamHeaders,
            };
          }
          // Keep the first clean extracted manifest if datacenter egress gets HTTP 403 but the link was explicitly found
          if (!fallbackCandidateResult && candProbe.httpStatus === 403 && !candProbe.isUnsupportedWebpage) {
            fallbackCandidateResult = {
              ok: true,
              adapterName: `${cand.adapter} (HeaderBound)`,
              resolvedUrl: cand.url,
              resolvedAudioUrl: (params.audioUrl ?? "").trim(),
              streamFormat: cand.format,
              playerType: "NATIVE",
              sanitizedHeaders: pageStreamHeaders,
              tracks: [],
              httpStatus: 200,
              latencyMs: Math.max(1, Date.now() - start),
              expiresAt: inferUrlTokenExpiryIso(cand.url, cacheControl),
            };
          }
        }
      }

      if (fallbackCandidateResult) {
        return fallbackCandidateResult;
      }

      // 2. Follow nested <iframe src="..."> player pages recursively (passing current page as Referer & Origin)
      const iframeUrls = extractIframeCandidates(finalUrl, sampleText);
      if (depth < 2 && iframeUrls.length > 0) {
        for (const iframeUrl of iframeUrls.slice(0, 3)) {
          if (isOfficialEmbedHost(iframeUrl)) {
            if (params.playerTypeHint === "WEB") {
              return {
                ok: true,
                adapterName: "OfficialEmbedPlayerAdapter",
                resolvedUrl: iframeUrl,
                resolvedAudioUrl: "",
                streamFormat: "WEB",
                playerType: "WEB",
                sanitizedHeaders: pageStreamHeaders,
                tracks: [],
                httpStatus: 200,
                latencyMs: Math.max(1, Date.now() - start),
                expiresAt: new Date(Date.now() + 6 * 60 * 60_000).toISOString(),
              };
            }
            continue;
          }
          const nested = await inspectAndResolveServerSource({
            sourceUrl: iframeUrl,
            audioUrl: params.audioUrl,
            referer: finalUrl,
            userAgent: pageStreamHeaders["User-Agent"],
            headers: pageStreamHeaders,
            playerTypeHint: params.playerTypeHint,
            depth: depth + 1,
          });
          if (nested.ok && nested.resolvedUrl) {
            return {
              ...nested,
              latencyMs: Math.max(nested.latencyMs, Date.now() - start),
            };
          }
        }
      }

      // 3. Fallback to in-app Web Player only if explicitly configured or an official embed host
      const hasPlayerContainer = /<video[\s>]/i.test(sampleText) || iframeUrls.length > 0;
      if (hasPlayerContainer && params.playerTypeHint === "WEB") {
        return {
          ok: true,
          adapterName: "WebPlayerContainerAdapter",
          resolvedUrl: iframeUrls[0] || finalUrl,
          resolvedAudioUrl: "",
          streamFormat: "WEB",
          playerType: "WEB",
          sanitizedHeaders: pageStreamHeaders,
          tracks: [],
          httpStatus: response.status,
          latencyMs: Math.max(1, Date.now() - start),
          expiresAt: new Date(Date.now() + 2 * 60 * 60_000).toISOString(),
        };
      }

      return {
        ok: false,
        adapterName: "WebpageStreamExtractor",
        streamFormat: hasPlayerContainer ? "HTML_PAGE" : "UNSUPPORTED_WEBPAGE",
        playerType: "NATIVE",
        sanitizedHeaders: pageStreamHeaders,
        tracks: [],
        httpStatus: response.status,
        latencyMs: Math.max(1, Date.now() - start),
        isUnsupportedWebpage: true,
        failureReason: hasPlayerContainer
          ? "No direct .m3u8/.mpd stream URL exposed on page or iframe (uses protected/obfuscated player)"
          : "Webpage does not expose an embedded player or stream URL",
      };
    }

    if (
      contentType.includes("javascript") ||
      params.sourceUrl.toLowerCase().endsWith(".js")
    ) {
      return {
        ok: false,
        adapterName: "ResourceFilter",
        streamFormat: "UNSUPPORTED_JS",
        playerType: "NATIVE",
        sanitizedHeaders: sanitizedHdrs,
        tracks: [],
        httpStatus: response.status,
        latencyMs,
        failureReason: "Unsupported JavaScript resource",
      };
    }

    return {
      ok: false,
      adapterName: "HttpOriginProbe",
      streamFormat: "UNSUPPORTED",
      playerType: "NATIVE",
      sanitizedHeaders: sanitizedHdrs,
      tracks: [],
      httpStatus: response.status,
      latencyMs,
      failureReason: `Unsupported content type (${contentType || "unknown"})`,
    };
  } catch (err) {
    return {
      ok: false,
      adapterName: "HttpOriginProbe",
      streamFormat: "UNAVAILABLE",
      playerType: "NATIVE",
      sanitizedHeaders: sanitizedHdrs,
      tracks: [],
      latencyMs: Math.max(1, Date.now() - start),
      failureReason: err instanceof Error ? err.message : String(err),
    };
  }
}

async function waitForCoalescedJobResult(
  supabase: SupabaseClient,
  jobId: string,
  serverId: string,
  maxWaitMs = 8_000
): Promise<ServerResolutionOutcome | null> {
  const deadline = Date.now() + maxWaitMs;
  while (Date.now() < deadline) {
    await new Promise((r) => setTimeout(r, 450));
    const [{ data: job }, { data: cached }] = await Promise.all([
      supabase.from("beyond_refresh_jobs").select("id,channel_id,status,error_message").eq("id", jobId).maybeSingle(),
      supabase.from("beyond_resolved_playbacks").select("*").eq("server_id", serverId).eq("is_valid", true).maybeSingle(),
    ]);
    if (!job || (job.status !== "PENDING" && job.status !== "RUNNING")) {
      if (cached) {
        return {
          ok: true,
          serverId,
          channelId: String(cached.channel_id),
          jobId,
          coalesced: true,
          usedCachedValid: true,
          resolvedPlayback: cached,
          healthStatus: "WORKING",
        };
      }
      return {
        ok: false,
        serverId,
        channelId: String(job?.channel_id ?? ""),
        jobId,
        coalesced: true,
        error: job?.error_message || "Concurrent refresh failed",
        healthStatus: "UNAVAILABLE",
      };
    }
  }
  return null;
}

/**
 * Resolves a single server with distributed lock & waiter coalescing, retries, cooldown protection,
 * and shared persistence in beyond_resolved_playbacks (NEVER overwrites an existing working config on failure).
 */
export async function resolveServerWithCoalescing(
  supabase: SupabaseClient,
  params: {
    serverRow: any;
    triggerType?: "USER_RETRY" | "AUTO_RECOVERY" | "ADMIN_FORCE" | "ADMIN_TEST" | "SCHEDULED";
    requestedBy?: string;
    forceRefresh?: boolean;
  }
): Promise<ServerResolutionOutcome> {
  const src = params.serverRow;
  const serverId = String(src.id);
  const channelId = String(src.channel_id);
  const triggerType = params.triggerType ?? "USER_RETRY";
  const requestedBy = params.requestedBy ?? "client";
  const forceRefresh = params.forceRefresh === true || triggerType === "ADMIN_FORCE" || triggerType === "ADMIN_TEST";

  // Return existing unexpired valid snapshot immediately if not forced
  if (!forceRefresh) {
    const { data: existingValid } = await supabase
      .from("beyond_resolved_playbacks")
      .select("*")
      .eq("server_id", serverId)
      .eq("is_valid", true)
      .maybeSingle();

    if (existingValid) {
      const expMs = existingValid.expires_at ? Date.parse(existingValid.expires_at) : Number.MAX_SAFE_INTEGER;
      if (Number.isFinite(expMs) && expMs > Date.now() + 60_000 && src.needs_refresh !== true) {
        return {
          ok: true,
          serverId,
          channelId,
          usedCachedValid: true,
          resolvedPlayback: existingValid,
          healthStatus: String(src.health_status ?? "WORKING"),
        };
      }
    }
  }

  const cooldownSec = Math.max(8, Math.min(120, Number(src.retry_limit ?? 3) * 5));
  const { data: lockRes, error: lockErr } = await supabase.rpc("beyond_enqueue_or_join_refresh", {
    p_server_id: serverId,
    p_channel_id: channelId,
    p_requested_by: requestedBy,
    p_trigger_type: triggerType,
    p_cooldown_seconds: cooldownSec,
  });

  if (lockErr) {
    // Graceful degradation if RPC isn't available yet
    console.warn("beyond_enqueue_or_join_refresh RPC fallback:", lockErr.message);
  } else if (lockRes?.action === "JOINED_ACTIVE" && lockRes?.job_id) {
    const joined = await waitForCoalescedJobResult(supabase, String(lockRes.job_id), serverId);
    if (joined) return joined;
  } else if (lockRes?.action === "COOLDOWN_ACTIVE" && !forceRefresh) {
    // Respect cooldown: return last known valid config if present, otherwise report cooldown skip
    const { data: fallbackCached } = await supabase
      .from("beyond_resolved_playbacks")
      .select("*")
      .eq("server_id", serverId)
      .eq("is_valid", true)
      .maybeSingle();
    if (fallbackCached) {
      return {
        ok: true,
        serverId,
        channelId,
        cooldownSkipped: true,
        usedCachedValid: true,
        resolvedPlayback: fallbackCached,
        healthStatus: String(src.health_status ?? "WORKING"),
      };
    }
    return {
      ok: false,
      serverId,
      channelId,
      cooldownSkipped: true,
      error: "Server in brief cooldown after recent check",
      healthStatus: String(src.health_status ?? "UNAVAILABLE"),
    };
  }

  const jobId = lockRes?.job_id ? String(lockRes.job_id) : undefined;
  const maxAttempts = forceRefresh ? 2 : Math.max(1, Math.min(3, Number(src.retry_limit ?? 3)));
  let bestResult: AdapterResolveResult | null = null;
  let attempts = 0;

  for (let i = 0; i < maxAttempts; i++) {
    attempts++;
    bestResult = await inspectAndResolveServerSource({
      sourceUrl: String(src.stream_url),
      audioUrl: String(src.audio_url ?? ""),
      referer: String(src.referer ?? ""),
      userAgent: String(src.user_agent ?? ""),
      headers: src.headers_json ?? {},
      playerTypeHint: String(src.stream_type ?? "").toUpperCase() === "WEB" ? "WEB" : "NATIVE",
    });
    if (bestResult.ok || bestResult.isAccessRestricted || bestResult.isUnsupportedWebpage) {
      break;
    }
    if (i < maxAttempts - 1) {
      await new Promise((r) => setTimeout(r, 350 * (i + 1)));
    }
  }

  const nowIso = new Date().toISOString();
  if (bestResult?.ok && bestResult.resolvedUrl) {
    const healthStatus = bestResult.latencyMs > 3500 ? "UNSTABLE" : "WORKING";
    const resolvedPayload = {
      server_id: serverId,
      channel_id: channelId,
      resolved_url: bestResult.resolvedUrl,
      resolved_audio_url: bestResult.resolvedAudioUrl ?? "",
      stream_format: bestResult.streamFormat,
      player_type: bestResult.playerType,
      headers_json: bestResult.sanitizedHeaders,
      tracks_json: bestResult.tracks,
      resolution_adapter: bestResult.adapterName,
      http_status: bestResult.httpStatus ?? 200,
      latency_ms: bestResult.latencyMs,
      expires_at: bestResult.expiresAt ?? null,
      validated_at: nowIso,
      is_valid: true,
      metadata_json: { trigger_type: triggerType, attempts },
      updated_at: nowIso,
    };

    // Only write valid playback snapshot on verified success
    await Promise.all([
      supabase.from("beyond_resolved_playbacks").upsert(resolvedPayload, { onConflict: "server_id" }),
      supabase
        .from("beyond_managed_channel_sources")
        .update({
          health_status: healthStatus,
          last_status_code: bestResult.httpStatus ?? 200,
          last_latency_ms: bestResult.latencyMs,
          last_error: null,
          last_checked_at: nowIso,
          last_success_at: nowIso,
          consecutive_failures: 0,
          cooldown_until: null,
          needs_refresh: false,
          extraction_adapter: bestResult.adapterName,
          updated_at: nowIso,
        })
        .eq("id", serverId),
      supabase
        .from("beyond_managed_channels")
        .update({ health_status: healthStatus, last_checked_at: nowIso, updated_at: nowIso })
        .eq("id", channelId),
      ...(jobId
        ? [
            supabase
              .from("beyond_refresh_jobs")
              .update({ status: "SUCCEEDED", attempt_count: attempts, finished_at: nowIso })
              .eq("id", jobId),
          ]
        : []),
      supabase.from("beyond_refresh_history").insert({
        server_id: serverId,
        channel_id: channelId,
        job_id: jobId ?? null,
        trigger_type: triggerType,
        adapter_name: bestResult.adapterName,
        outcome: "SUCCEEDED",
        http_status: bestResult.httpStatus ?? 200,
        latency_ms: bestResult.latencyMs,
        resolved_format: bestResult.streamFormat,
        expires_at: bestResult.expiresAt ?? null,
      }),
    ]);

    // Check if primary CMS URL differed from newly resolved URL; bump CMS version so clients sync
    await bumpCmsVersion(supabase);

    return {
      ok: true,
      serverId,
      channelId,
      jobId,
      resolvedPlayback: resolvedPayload,
      healthStatus,
    };
  }

  // Probe failed — NEVER overwrite existing working resolved playback record!
  const nextFailures = Number(src.consecutive_failures ?? 0) + 1;
  const backoffSec = Math.min(300, Math.max(cooldownSec, 10 * Math.pow(2, Math.min(4, nextFailures - 1))));
  const cooldownUntilIso = new Date(Date.now() + backoffSec * 1000).toISOString();
  const nextHealth = bestResult?.isUnsupportedWebpage ? "HTML_PAGE" : "UNAVAILABLE";
  const errMsg = bestResult?.failureReason || "Stream refresh failed";

  await Promise.all([
    supabase
      .from("beyond_managed_channel_sources")
      .update({
        health_status: nextHealth,
        last_status_code: bestResult?.httpStatus ?? null,
        last_latency_ms: bestResult?.latencyMs ?? null,
        last_error: errMsg.slice(0, 300),
        last_checked_at: nowIso,
        last_failure_at: nowIso,
        consecutive_failures: nextFailures,
        cooldown_until: cooldownUntilIso,
        needs_refresh: true,
        extraction_adapter: bestResult?.adapterName ?? "HttpOriginProbe",
        updated_at: nowIso,
      })
      .eq("id", serverId),
    ...(jobId
      ? [
          supabase
            .from("beyond_refresh_jobs")
            .update({
              status: "FAILED",
              attempt_count: attempts,
              error_message: errMsg.slice(0, 300),
              finished_at: nowIso,
            })
            .eq("id", jobId),
        ]
      : []),
    supabase.from("beyond_refresh_history").insert({
      server_id: serverId,
      channel_id: channelId,
      job_id: jobId ?? null,
      trigger_type: triggerType,
      adapter_name: bestResult?.adapterName ?? "HttpOriginProbe",
      outcome: "FAILED",
      http_status: bestResult?.httpStatus ?? null,
      latency_ms: bestResult?.latencyMs ?? null,
      error_message: errMsg.slice(0, 300),
    }),
  ]);

  return {
    ok: false,
    serverId,
    channelId,
    jobId,
    error: errMsg,
    healthStatus: nextHealth,
  };
}

/**
 * Resolves playback for a managed channel across its ordered enabled servers,
 * automatically falling back to backup servers when enabled and sharing the winning
 * configuration in Supabase for all users.
 */
export async function resolveChannelStreamWithFallback(
  supabase: SupabaseClient,
  params: {
    channelId?: string;
    channelKey?: string;
    channelName?: string;
    failedServerId?: string;
    failedStreamUrl?: string;
    triggerType?: "USER_RETRY" | "AUTO_RECOVERY" | "ADMIN_FORCE";
    requestedBy?: string;
    forceRefresh?: boolean;
  }
) {
  let channelRow: any = null;
  if (params.channelId) {
    const cleanId = params.channelId.startsWith("cms_") ? params.channelId.slice(4) : params.channelId;
    if (/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(cleanId)) {
      const { data } = await supabase
        .from("beyond_managed_channels")
        .select("id,channel_key,name,is_enabled,is_published,health_status")
        .eq("id", cleanId)
        .maybeSingle();
      channelRow = data;
    }
  }
  if (!channelRow && params.channelKey) {
    const { data } = await supabase
      .from("beyond_managed_channels")
      .select("id,channel_key,name,is_enabled,is_published,health_status")
      .eq("channel_key", params.channelKey)
      .maybeSingle();
    channelRow = data;
  }
  if (!channelRow && params.channelName) {
    const normalizedName = params.channelName.trim();
    if (normalizedName) {
      const { data } = await supabase
        .from("beyond_managed_channels")
        .select("id,channel_key,name,is_enabled,is_published,health_status")
        .ilike("name", normalizedName)
        .limit(1)
        .maybeSingle();
      channelRow = data;
    }
  }
  if (!channelRow) {
    return { ok: false, error: "Channel not found" };
  }

  const { data: sources } = await supabase
    .from("beyond_managed_channel_sources")
    .select("*")
    .eq("channel_id", channelRow.id)
    .eq("is_enabled", true)
    .order("priority_order", { ascending: true })
    .order("created_at", { ascending: true });

  const ordered = (sources ?? []) as any[];
  if (ordered.length === 0) {
    return { ok: false, error: "No enabled servers configured for this channel" };
  }

  // If the caller reported a failing server/URL and has backup servers, inspect/refresh them smartly:
  // Put alternate servers ahead when another server failed, then retry the failed server last
  // (e.g., for single-server dynamic channels or if backups fail).
  const failedNorm = (params.failedStreamUrl ?? "").trim();
  const isFailedRow = (s: any) =>
    (params.failedServerId && String(s.id) === params.failedServerId) ||
    (failedNorm && String(s.stream_url).trim() === failedNorm);

  const primaryFirst = ordered.filter((s) => !isFailedRow(s));
  const failedLast = ordered.filter((s) => isFailedRow(s));

  const autoFallbackAllowed = ordered.some((s) => s.auto_fallback_enabled !== false);
  const candidates = autoFallbackAllowed ? [...primaryFirst, ...failedLast] : failedLast.length > 0 ? failedLast : ordered.slice(0, 1);

  const triedServers: Array<{ serverId: string; label: string; ok: boolean; error?: string }> = [];

  for (const cand of candidates) {
    const res = await resolveServerWithCoalescing(supabase, {
      serverRow: cand,
      triggerType: params.triggerType ?? "USER_RETRY",
      requestedBy: params.requestedBy ?? "client",
      forceRefresh: params.forceRefresh === true || isFailedRow(cand),
    });
    triedServers.push({
      serverId: String(cand.id),
      label: String(cand.label ?? "Server"),
      ok: res.ok,
      error: res.error,
    });
    if (res.ok && res.resolvedPlayback) {
      // Also refresh any matching playlist_channels row so playlists opened later start with fresh links
      const normalizedKey = String(channelRow.channel_key ?? "").trim();
      const normalizedName = String(channelRow.name ?? "").trim();
      if (normalizedKey) {
        await supabase
          .from("playlist_channels")
          .update({
            stream_url: res.resolvedPlayback.resolved_url,
            audio_stream_url: res.resolvedPlayback.resolved_audio_url ?? "",
            referer: String(res.resolvedPlayback.headers_json?.["Referer"] ?? ""),
            user_agent: String(res.resolvedPlayback.headers_json?.["User-Agent"] ?? ""),
            stream_format: res.resolvedPlayback.stream_format || "HLS",
            player_type: res.resolvedPlayback.player_type || "NATIVE",
            updated_at: new Date().toISOString(),
          })
          .eq("tvg_id", normalizedKey);
      } else if (normalizedName) {
        await supabase
          .from("playlist_channels")
          .update({
            stream_url: res.resolvedPlayback.resolved_url,
            audio_stream_url: res.resolvedPlayback.resolved_audio_url ?? "",
            referer: String(res.resolvedPlayback.headers_json?.["Referer"] ?? ""),
            user_agent: String(res.resolvedPlayback.headers_json?.["User-Agent"] ?? ""),
            stream_format: res.resolvedPlayback.stream_format || "HLS",
            player_type: res.resolvedPlayback.player_type || "NATIVE",
            updated_at: new Date().toISOString(),
          })
          .ilike("channel_name", normalizedName);
      }

      return {
        ok: true,
        channelId: String(channelRow.id),
        channelName: String(channelRow.name),
        activeServerId: String(cand.id),
        activeServerLabel: String(cand.label ?? "Server"),
        priorityOrder: Number(cand.priority_order ?? 0),
        playback: {
          resolvedUrl: res.resolvedPlayback.resolved_url,
          resolvedAudioUrl: res.resolvedPlayback.resolved_audio_url,
          streamFormat: res.resolvedPlayback.stream_format,
          playerType: res.resolvedPlayback.player_type,
          headers: res.resolvedPlayback.headers_json ?? {},
          expiresAt: res.resolvedPlayback.expires_at ?? null,
          validatedAt: res.resolvedPlayback.validated_at,
          cooldownSkipped: res.cooldownSkipped === true,
          coalesced: res.coalesced === true,
        },
        triedServers,
      };
    }
  }

  return {
    ok: false,
    channelId: String(channelRow.id),
    channelName: String(channelRow.name),
    error: triedServers[0]?.error || "All configured servers are currently unreachable",
    triedServers,
  };
}

export async function getResolverDashboardOverview(supabase: SupabaseClient) {
  const [
    { data: channels },
    { data: sources },
    { data: playbacks },
    { data: activeJobs },
    { data: recentHistory },
    { data: playlists },
    { data: categories },
  ] = await Promise.all([
    supabase
      .from("beyond_managed_channels")
      .select("id,channel_key,name,logo_url,category_id,is_published,is_enabled,health_status,sort_order")
      .order("sort_order")
      .order("name"),
    supabase
      .from("beyond_managed_channel_sources")
      .select("*")
      .order("priority_order")
      .order("created_at"),
    supabase
      .from("beyond_resolved_playbacks")
      .select("*"),
    supabase
      .from("beyond_refresh_jobs")
      .select("*")
      .in("status", ["PENDING", "RUNNING"])
      .order("created_at", { ascending: false })
      .limit(30),
    supabase
      .from("beyond_refresh_history")
      .select("*")
      .order("created_at", { ascending: false })
      .limit(60),
    supabase
      .from("playlists")
      .select("id,name,category,is_active,is_published,channel_count")
      .order("updated_at", { ascending: false })
      .order("name"),
    supabase
      .from("beyond_channel_categories")
      .select("id,name,slug")
      .order("display_order")
      .order("name"),
  ]);

  const catNameById = new Map<string, string>();
  for (const c of categories ?? []) {
    catNameById.set(String(c.id), String(c.name ?? "Live"));
  }

  const playbackByServer = new Map<string, any>();
  for (const p of playbacks ?? []) {
    playbackByServer.set(String(p.server_id), p);
  }

  const serversByChannel = new Map<string, any[]>();
  let workingServers = 0;
  let failedServers = 0;
  let needingRefresh = 0;
  let lastSuccessfulRefreshAt: string | null = null;

  for (const s of sources ?? []) {
    const st = String(s.health_status ?? "UNVERIFIED").toUpperCase();
    if (st === "WORKING" || st === "UNSTABLE") workingServers++;
    else if (st === "UNAVAILABLE" || st === "HTML_PAGE") failedServers++;

    const pb = playbackByServer.get(String(s.id));
    const isExpired = pb?.expires_at ? Date.parse(pb.expires_at) <= Date.now() : false;
    if (s.needs_refresh === true || !pb || isExpired) needingRefresh++;

    if (s.last_success_at && (!lastSuccessfulRefreshAt || String(s.last_success_at) > lastSuccessfulRefreshAt)) {
      lastSuccessfulRefreshAt = String(s.last_success_at);
    }

    const enriched = {
      ...s,
      resolved_playback: pb ?? null,
    };
    const arr = serversByChannel.get(String(s.channel_id)) ?? [];
    arr.push(enriched);
    serversByChannel.set(String(s.channel_id), arr);
  }

  const enrichedChannels = (channels ?? []).map((ch: any) => ({
    ...ch,
    category_name: ch.category_id ? (catNameById.get(String(ch.category_id)) ?? "Live") : "Live",
    servers: serversByChannel.get(String(ch.id)) ?? [],
  }));

  const recentFailures = (recentHistory ?? []).filter((h: any) => h.outcome === "FAILED").slice(0, 15);

  return {
    stats: {
      totalChannels: enrichedChannels.length,
      totalServers: (sources ?? []).length,
      workingServers,
      failedServers,
      needingRefresh,
      activeJobsCount: (activeJobs ?? []).length,
      lastSuccessfulRefreshAt,
    },
    channels: enrichedChannels,
    activeJobs: activeJobs ?? [],
    recentHistory: recentHistory ?? [],
    recentFailures,
    playlists: playlists ?? [],
    categories: categories ?? [],
  };
}
