import { corsHeaders, jsonResponse } from "../_shared/auth.ts";
import {
  authenticateRequest,
  createServiceSupabase,
  forbiddenResponse,
  hasAdminPermission,
  resolveAdminAccess,
  unauthorizedResponse,
  writeAuditLog,
} from "../_shared/beyondAuth.ts";
import {
  getResolverDashboardOverview,
  inspectAndResolveServerSource,
  resolveChannelStreamWithFallback,
  resolveServerWithCoalescing,
} from "../_shared/streamResolver.ts";

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });

  const supabase = createServiceSupabase();
  let body: any = {};
  try {
    if (req.method === "POST") body = await req.json();
  } catch {
    body = {};
  }

  const action = String(body?.action ?? "refresh_channel").trim();

  try {
    // Public/client silent playback resolution & "Try Again" recovery
    if (action === "resolve_channel" || action === "refresh_channel") {
      const hasUserToken = Boolean(req.headers.get("x-beyond-user-token")?.trim());
      let requestedBy = "guest";
      if (hasUserToken) {
        const verified = await authenticateRequest(req, body).catch(() => null);
        if (verified?.userId) requestedBy = verified.userId;
      }
      const res = await resolveChannelStreamWithFallback(supabase, {
        channelId: body?.channelId ? String(body.channelId).trim() : undefined,
        channelKey: body?.channelKey ? String(body.channelKey).trim() : undefined,
        failedServerId: body?.failedServerId ? String(body.failedServerId).trim() : undefined,
        failedStreamUrl: body?.failedStreamUrl ? String(body.failedStreamUrl).trim() : undefined,
        triggerType: action === "refresh_channel" ? "USER_RETRY" : "AUTO_RECOVERY",
        requestedBy,
        forceRefresh: action === "refresh_channel" || body?.forceRefresh === true,
      });
      return jsonResponse(res, res.ok ? 200 : 502);
    }

    // All management & inspection actions require verified Admin authentication
    const verified = await authenticateRequest(req, body);
    if (!verified) return unauthorizedResponse("Missing valid authorization token");

    const access = await resolveAdminAccess(supabase, verified);
    if (!access.isAdmin || (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager"))) {
      return forbiddenResponse("Admin permissions required");
    }

    switch (action) {
      case "admin_overview": {
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, overview });
      }

      case "test_url": {
        const url = String(body?.streamUrl ?? "").trim();
        const res = await inspectAndResolveServerSource({
          sourceUrl: url,
          audioUrl: String(body?.audioUrl ?? ""),
          referer: String(body?.referer ?? ""),
          userAgent: String(body?.userAgent ?? ""),
          headers: body?.headers ?? {},
          playerTypeHint: body?.playerTypeHint ? String(body.playerTypeHint) : undefined,
        });
        return jsonResponse({ ok: true, result: res });
      }

      case "refresh_server": {
        const serverId = String(body?.serverId ?? "").trim();
        if (!serverId) return jsonResponse({ error: "serverId required" }, 400);
        const { data: src, error } = await supabase
          .from("beyond_managed_channel_sources")
          .select("*")
          .eq("id", serverId)
          .maybeSingle();
        if (error || !src) return jsonResponse({ error: "Server source not found" }, 404);

        const out = await resolveServerWithCoalescing(supabase, {
          serverRow: src,
          triggerType: "ADMIN_FORCE",
          requestedBy: verified.email,
          forceRefresh: true,
        });
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_REFRESH_SERVER", "channel_source", serverId, {
          ok: out.ok,
          healthStatus: out.healthStatus,
          error: out.error,
        });
        return jsonResponse({ ok: out.ok, outcome: out, overview: await getResolverDashboardOverview(supabase) });
      }

      case "refresh_all": {
        const { data: sources } = await supabase
          .from("beyond_managed_channel_sources")
          .select("*")
          .eq("is_enabled", true)
          .limit(80);
        const rows = sources ?? [];
        let succeeded = 0;
        let failed = 0;
        for (let i = 0; i < rows.length; i += 5) {
          const slice = rows.slice(i, i + 5);
          const outcomes = await Promise.all(
            slice.map((s: any) =>
              resolveServerWithCoalescing(supabase, {
                serverRow: s,
                triggerType: "ADMIN_FORCE",
                requestedBy: verified.email,
                forceRefresh: true,
              })
            )
          );
          for (const o of outcomes) {
            if (o.ok) succeeded++;
            else failed++;
          }
        }
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_REFRESH_ALL", "channel_sources", "all", {
          total: rows.length,
          succeeded,
          failed,
        });
        return jsonResponse({ ok: true, total: rows.length, succeeded, failed, overview: await getResolverDashboardOverview(supabase) });
      }

      default:
        return jsonResponse({ error: `Unknown resolver action: ${action}` }, 400);
    }
  } catch (err) {
    return jsonResponse({ error: err instanceof Error ? err.message : String(err) }, 500);
  }
});
