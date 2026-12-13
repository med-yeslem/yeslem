import { corsHeaders, jsonResponse } from "../_shared/auth.ts";
import {
  authenticateRequest,
  createServiceSupabase,
  ensureBeyondUserRecord,
  forbiddenResponse,
  generateCryptoCode,
  hasAdminPermission,
  isOwnerEmail,
  resolveAdminAccess,
  unauthorizedResponse,
  writeAuditLog,
} from "../_shared/beyondAuth.ts";
import {
  dispatchPushToUsers,
  grantSubscriptionDuration,
  processQualifyingPurchaseReferral,
} from "../_shared/beyondBusiness.ts";
import {
  bumpCmsVersion,
  makeSafeCategorySlug,
  makeSafeChannelKey,
} from "../_shared/aiToolsAndCms.ts";
import { validatePublicHttpUrl } from "../_shared/aiSecurity.ts";
import {
  getResolverDashboardOverview,
  inspectAndResolveServerSource,
  resolveServerWithCoalescing,
} from "../_shared/streamResolver.ts";

function extractErrorMessage(err: unknown): string {
  if (typeof err === "string") {
    const clean = err.trim();
    return clean && clean !== "[object Object]" ? clean : "Request failed";
  }
  if (err instanceof Error && err.message) return err.message;
  if (err && typeof err === "object") {
    const anyErr = err as Record<string, unknown>;
    const parts = [anyErr.message, anyErr.details, anyErr.hint]
      .filter((v) => typeof v === "string" && String(v).trim().length > 0)
      .map((v) => String(v).trim());
    if (parts.length > 0) return parts.join(" — ");
    try {
      const json = JSON.stringify(err);
      if (json && json !== "{}") return json;
    } catch {
      // ignore stringify errors
    }
  }
  return "Unexpected server error";
}

function decodeValidatedPlaylistLogoBase64(dataUrlOrB64: string): { bytes: Uint8Array; ext: string; mime: string } | null {
  let clean = dataUrlOrB64.trim();
  let declaredMime = "";
  if (clean.startsWith("data:")) {
    const commaIdx = clean.indexOf(",");
    if (commaIdx < 0) return null;
    const header = clean.slice(5, commaIdx).toLowerCase();
    declaredMime = header.split(";")[0];
    clean = clean.slice(commaIdx + 1);
  }
  const binStr = atob(clean);
  if (binStr.length < 32 || binStr.length > 5 * 1024 * 1024) return null;
  const bytes = new Uint8Array(binStr.length);
  for (let i = 0; i < binStr.length; i++) bytes[i] = binStr.charCodeAt(i);

  const isJpeg = bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
  const isPng = bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47;
  const isWebp =
    bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46 &&
    bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50;

  if (isJpeg) return { bytes, ext: "jpg", mime: "image/jpeg" };
  if (isPng) return { bytes, ext: "png", mime: "image/png" };
  if (isWebp) return { bytes, ext: "webp", mime: "image/webp" };
  if (declaredMime === "image/jpeg") return { bytes, ext: "jpg", mime: "image/jpeg" };
  return null;
}

const DISALLOWED_STATIC_ASSET_EXTENSIONS = [
  ".js", ".mjs", ".css", ".json",
  ".png", ".jpg", ".jpeg", ".webp", ".svg", ".gif",
];

function validatePlaylistStreamUrl(
  raw: string,
  playerType: string = "NATIVE"
): { ok: boolean; reason?: string; detectedFormat: string } {
  const trimmed = raw.trim();
  if (!trimmed) return { ok: false, reason: "Missing stream URL", detectedFormat: "HLS" };
  const lower = trimmed.toLowerCase();
  const normalizedPlayer = playerType.trim().toUpperCase() === "WEB" ? "WEB" : "NATIVE";
  const isHttp = lower.startsWith("http://") || lower.startsWith("https://");
  const isAllowedScheme = normalizedPlayer === "WEB"
    ? isHttp
    : (isHttp || lower.startsWith("rtmp://") || lower.startsWith("rtsp://"));
  if (!isAllowedScheme) {
    return {
      ok: false,
      reason: normalizedPlayer === "WEB"
        ? "Web Player URLs must start with http:// or https://"
        : "Unsupported stream scheme",
      detectedFormat: normalizedPlayer === "WEB" ? "WEB" : "HLS",
    };
  }

  let pathname = "";
  let host = "";
  try {
    const parsed = new URL(trimmed);
    pathname = parsed.pathname.toLowerCase();
    host = parsed.hostname.toLowerCase();
  } catch {
    return { ok: false, reason: "Malformed stream URL", detectedFormat: "HLS" };
  }

  if (
    host === "localhost" ||
    host === "127.0.0.1" ||
    host.startsWith("10.") ||
    host.startsWith("192.168.") ||
    host === "169.254.169.254"
  ) {
    return { ok: false, reason: "Private or local network URLs are not allowed", detectedFormat: "HLS" };
  }

  if (DISALLOWED_STATIC_ASSET_EXTENSIONS.some((ext) => pathname.endsWith(ext))) {
    return { ok: false, reason: "Static JavaScript, CSS, JSON, or image file is not a playable stream", detectedFormat: "HLS" };
  }

  const detectedFormat =
    normalizedPlayer === "WEB"
      ? "WEB"
      : pathname.endsWith(".aac") || pathname.endsWith(".mp3") || pathname.endsWith(".m4a") || pathname.endsWith(".opus") || pathname.endsWith(".ogg")
      ? "AUDIO"
      : pathname.endsWith(".mpd") || lower.includes("format=mpd") || lower.includes("/dash/")
      ? "DASH"
      : pathname.endsWith(".ts")
      ? "TS"
      : pathname.endsWith(".mp4")
      ? "MP4"
      : "HLS";
  return { ok: true, detectedFormat };
}

function validateOptionalHttpUrl(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  const lower = trimmed.toLowerCase();
  if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
    throw new Error("URL must start with http:// or https://");
  }
  return trimmed;
}

function sanitizeWebsiteIntegrationConfig(rawInput: any, existing?: any): {
  config: Record<string, unknown>;
  nativeLiveEnabled: boolean;
} {
  const src = rawInput && typeof rawInput === "object" ? rawInput : {};
  const prev = existing && typeof existing === "object" ? existing : {};

  const enabled = src.enabled !== undefined ? Boolean(src.enabled) : Boolean(prev.enabled);
  const nativeLiveEnabled = src.native_live_tv_enabled !== undefined
    ? src.native_live_tv_enabled !== false
    : (prev.native_live_tv_enabled !== undefined ? prev.native_live_tv_enabled !== false : true);

  const rawUrl = String(src.website_url ?? prev.website_url ?? "").trim().slice(0, 1000);
  let websiteUrl = "";
  if (rawUrl) {
    const check = validatePublicHttpUrl(rawUrl);
    if (!check.ok) {
      throw new Error(`Website URL rejected: ${check.reason}`);
    }
    websiteUrl = check.url.toString();
  }
  if (enabled && !websiteUrl) {
    throw new Error("A valid public http:// or https:// website URL is required when enabling Website Integration");
  }

  const rawLogo = String(src.logo_url ?? prev.logo_url ?? "").trim().slice(0, 1000);
  let logoUrl = "";
  if (rawLogo) {
    const logoCheck = validatePublicHttpUrl(rawLogo);
    if (!logoCheck.ok) {
      throw new Error(`Website logo URL rejected: ${logoCheck.reason}`);
    }
    logoUrl = logoCheck.url.toString();
  }

  const displayName = String(src.display_name ?? prev.display_name ?? "").trim().slice(0, 120);
  const fgCode = String(src.fg_code !== undefined ? src.fg_code : (prev.fg_code ?? "")).trim().slice(0, 128);
  const shareFgCodeWithUsers = src.share_fg_code_with_users !== undefined
    ? Boolean(src.share_fg_code_with_users)
    : (prev.share_fg_code_with_users !== undefined ? Boolean(prev.share_fg_code_with_users) : true);
  const allowUserFgCode = src.allow_user_fg_code !== undefined
    ? Boolean(src.allow_user_fg_code)
    : Boolean(prev.allow_user_fg_code);
  const adBlockEnabled = src.ad_block_enabled !== undefined
    ? src.ad_block_enabled !== false
    : (prev.ad_block_enabled !== undefined ? prev.ad_block_enabled !== false : true);
  const popupBlockEnabled = src.popup_block_enabled !== undefined
    ? src.popup_block_enabled !== false
    : (prev.popup_block_enabled !== undefined ? prev.popup_block_enabled !== false : true);

  const nowIso = new Date().toISOString();
  return {
    nativeLiveEnabled,
    config: {
      enabled,
      native_live_tv_enabled: nativeLiveEnabled,
      website_url: websiteUrl,
      display_name: displayName,
      logo_url: logoUrl,
      fg_code: fgCode,
      share_fg_code_with_users: shareFgCodeWithUsers,
      allow_user_fg_code: allowUserFgCode,
      ad_block_enabled: adBlockEnabled,
      popup_block_enabled: popupBlockEnabled,
      updated_at: nowIso,
    },
  };
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });

  const verified = await authenticateRequest(req);
  if (!verified) return unauthorizedResponse("Sign in with Google required");

  const supabase = createServiceSupabase();
  await ensureBeyondUserRecord(supabase, verified);
  const access = await resolveAdminAccess(supabase, verified);
  if (!access.isAdmin) {
    return forbiddenResponse("Owner or delegated staff privileges required");
  }

  let body: any = {};
  try {
    body = await req.json();
  } catch {
    body = {};
  }

  const action = String(body?.action ?? "get_overview").trim();

  const requirePerm = (perm: string): Response | null => {
    if (!hasAdminPermission(access, perm)) {
      return forbiddenResponse(`Missing permission: ${perm}`);
    }
    return null;
  };

  try {
    switch (action) {
      // 1. Overview & Analytics
      case "get_overview": {
        const denied = requirePerm("overview");
        if (denied) return denied;

        const nowIso = new Date().toISOString();
        const weekAgoIso = new Date(Date.now() - 7 * 86_400_000).toISOString();

        const [
          { count: totalUsers },
          { count: active7dUsers },
          { count: suspendedUsers },
          { data: activeSubs },
          { data: approvedBankily },
          { data: pendingBankily },
          { data: succeededCard },
          { count: redemptionsCount },
          { data: referralsRows },
          { count: sentNotifCount },
          { count: activeAnnouncementsCount },
        ] = await Promise.all([
          supabase.from("beyond_users").select("user_id", { count: "exact", head: true }),
          supabase.from("beyond_users").select("user_id", { count: "exact", head: true }).gte("last_active_at", weekAgoIso),
          supabase.from("beyond_users").select("user_id", { count: "exact", head: true }).eq("account_status", "SUSPENDED"),
          supabase.from("beyond_user_subscriptions").select("user_id").in("status", ["ACTIVE", "TRIAL"]).gt("expires_at", nowIso),
          supabase.from("beyond_bankily_payments").select("amount_expected,currency").eq("status", "APPROVED"),
          supabase.from("beyond_bankily_payments").select("amount_expected,currency").in("status", ["PENDING", "NEEDS_MORE_PROOF"]),
          supabase.from("beyond_card_transactions").select("amount,currency").eq("status", "SUCCEEDED"),
          supabase.from("beyond_redemption_history").select("id", { count: "exact", head: true }),
          supabase.from("beyond_referrals").select("status"),
          supabase.from("beyond_notification_history").select("id", { count: "exact", head: true }).eq("status", "SENT"),
          supabase.from("beyond_announcements").select("id", { count: "exact", head: true }).eq("is_active", true),
        ]);

        const activePremiumUsers = new Set((activeSubs ?? []).map((s: any) => s.user_id)).size;
        const confirmedMru = (approvedBankily ?? [])
          .filter((p: any) => p.currency === "MRU")
          .reduce((acc: number, p: any) => acc + Number(p.amount_expected ?? 0), 0);
        const confirmedUsd = (approvedBankily ?? [])
          .filter((p: any) => p.currency === "USD")
          .reduce((acc: number, p: any) => acc + Number(p.amount_expected ?? 0), 0) +
          (succeededCard ?? []).reduce((acc: number, t: any) => acc + Number(t.amount ?? 0), 0);
        const pendingMru = (pendingBankily ?? [])
          .filter((p: any) => p.currency === "MRU")
          .reduce((acc: number, p: any) => acc + Number(p.amount_expected ?? 0), 0);

        const successfulReferrals = (referralsRows ?? []).filter((r: any) => r.status === "QUALIFIED" || r.status === "REWARDED").length;

        return jsonResponse({
          overview: {
            totalUsers: totalUsers ?? 0,
            activeUsers7d: active7dUsers ?? 0,
            activePremiumUsers,
            freeOrExpiredUsers: Math.max(0, (totalUsers ?? 0) - activePremiumUsers),
            suspendedUsers: suspendedUsers ?? 0,
            confirmedRevenueMru: confirmedMru,
            confirmedRevenueUsd: confirmedUsd,
            pendingBankilyCount: (pendingBankily ?? []).length,
            pendingBankilyMru: pendingMru,
            totalRedemptions: redemptionsCount ?? 0,
            totalReferrals: (referralsRows ?? []).length,
            successfulReferrals,
            notificationsDelivered: sentNotifCount ?? 0,
            activeAnnouncements: activeAnnouncementsCount ?? 0,
          },
          adminAccess: access,
        });
      }

      // 2. Users & Accounts
      case "list_users": {
        const denied = requirePerm("users");
        if (denied) return denied;
        const q = String(body?.query ?? "").trim().toLowerCase();

        let queryBuilder = supabase
          .from("beyond_users")
          .select("*")
          .order("last_active_at", { ascending: false })
          .limit(60);

        if (q) {
          queryBuilder = queryBuilder.or(
            `email.ilike.%${q}%,display_name.ilike.%${q}%,handle.ilike.%${q}%,user_id.ilike.%${q}%`
          );
        }

        const [{ data: users }, { data: subs }] = await Promise.all([
          queryBuilder,
          supabase
            .from("beyond_user_subscriptions")
            .select("user_id, plan_key, status, expires_at")
            .in("status", ["ACTIVE", "TRIAL"])
            .gt("expires_at", new Date().toISOString()),
        ]);

        const subMap = new Map<string, any>();
        for (const s of subs ?? []) {
          const prev = subMap.get(s.user_id);
          if (!prev || Date.parse(s.expires_at) > Date.parse(prev.expires_at)) {
            subMap.set(s.user_id, s);
          }
        }

        const enriched = (users ?? []).map((u: any) => {
          const active = subMap.get(u.user_id);
          return {
            ...u,
            isPremium: Boolean(active),
            activePlanKey: active?.plan_key ?? null,
            premiumExpiresAt: active?.expires_at ?? null,
          };
        });

        return jsonResponse({ users: enriched });
      }

      case "get_user_detail": {
        const denied = requirePerm("users");
        if (denied) return denied;
        const targetUserId = String(body?.userId ?? "").trim();
        if (!targetUserId) return jsonResponse({ error: "Missing userId" }, 400);

        const [
          { data: user },
          { data: subscriptions },
          { data: payments },
          { data: redemptions },
          { data: referralsMade },
          { data: overrides },
        ] = await Promise.all([
          supabase.from("beyond_users").select("*").eq("user_id", targetUserId).maybeSingle(),
          supabase.from("beyond_user_subscriptions").select("*").eq("user_id", targetUserId).order("created_at", { ascending: false }),
          supabase.from("beyond_bankily_payments").select("*").eq("user_id", targetUserId).order("created_at", { ascending: false }),
          supabase.from("beyond_redemption_history").select("*").eq("user_id", targetUserId).order("redeemed_at", { ascending: false }),
          supabase.from("beyond_referrals").select("*").eq("inviter_user_id", targetUserId).order("created_at", { ascending: false }),
          supabase.from("beyond_user_feature_overrides").select("*").eq("user_id", targetUserId),
        ]);

        return jsonResponse({
          user,
          subscriptions: subscriptions ?? [],
          payments: payments ?? [],
          redemptions: redemptions ?? [],
          referralsMade: referralsMade ?? [],
          featureOverrides: overrides ?? [],
        });
      }

      case "manage_user_status": {
        const denied = requirePerm("users");
        if (denied) return denied;
        const targetUserId = String(body?.userId ?? "").trim();
        const nextStatus = body?.suspend === true ? "SUSPENDED" : "ACTIVE";
        const reason = String(body?.reason ?? "").trim() || null;

        const { data: targetUser } = await supabase
          .from("beyond_users")
          .select("email")
          .eq("user_id", targetUserId)
          .maybeSingle();
        if (isOwnerEmail(targetUser?.email)) {
          return forbiddenResponse("Owner account cannot be suspended");
        }

        const { data: updated, error } = await supabase
          .from("beyond_users")
          .update({
            account_status: nextStatus,
            suspension_reason: nextStatus === "SUSPENDED" ? reason : null,
            updated_at: new Date().toISOString(),
          })
          .eq("user_id", targetUserId)
          .select("*")
          .single();
        if (error) throw error;

        await writeAuditLog(supabase, verified, access.roleName, `USER_${nextStatus}`, "user", targetUserId, { reason });
        return jsonResponse({ ok: true, user: updated });
      }

      // 3. Subscriptions Management
      case "manage_user_subscription": {
        const denied = requirePerm("subscriptions");
        if (denied) return denied;
        const targetUserId = String(body?.userId ?? "").trim();
        const op = String(body?.operation ?? "GRANT").toUpperCase(); // GRANT | EXTEND | SHORTEN | REVOKE
        const planKey = String(body?.planKey ?? "1_month");
        const days = Math.max(1, Math.min(3650, Number(body?.days ?? 30) || 30));
        const reason = String(body?.reason ?? "Admin update").trim();

        const nowIso = new Date().toISOString();
        if (op === "REVOKE") {
          await supabase
            .from("beyond_user_subscriptions")
            .update({ status: "REVOKED", cancelled_at: nowIso, notes: reason, updated_at: nowIso })
            .eq("user_id", targetUserId)
            .in("status", ["ACTIVE", "TRIAL"]);
        } else if (op === "SHORTEN") {
          const { data: active } = await supabase
            .from("beyond_user_subscriptions")
            .select("*")
            .eq("user_id", targetUserId)
            .in("status", ["ACTIVE", "TRIAL"])
            .gt("expires_at", nowIso)
            .order("expires_at", { ascending: false })
            .limit(1)
            .maybeSingle();
          if (active) {
            const newExpMs = Date.parse(active.expires_at) - days * 86_400_000;
            const nextStatus = newExpMs <= Date.now() ? "EXPIRED" : active.status;
            await supabase
              .from("beyond_user_subscriptions")
              .update({
                expires_at: new Date(Math.max(Date.now(), newExpMs)).toISOString(),
                status: nextStatus,
                notes: reason,
                updated_at: nowIso,
              })
              .eq("id", active.id);
          }
        } else {
          await grantSubscriptionDuration(supabase, {
            userId: targetUserId,
            planKey,
            durationDays: days,
            source: "ADMIN_MANUAL",
            isPaidQualifying: Boolean(body?.countsAsPaid),
            notes: reason,
          });
        }

        await writeAuditLog(supabase, verified, access.roleName, `SUBSCRIPTION_${op}`, "user", targetUserId, {
          planKey,
          days,
          reason,
        });

        await dispatchPushToUsers(supabase, {
          userIds: [targetUserId],
          categoryKey: "subscription",
          dedupePrefix: `admin_sub_${op}_${Date.now()}`,
          title: op === "REVOKE" ? "Subscription Updated" : "Beyond Premium Updated",
          body: op === "REVOKE"
            ? "Your Beyond Premium access was updated by support."
            : `Your Beyond Premium subscription has been updated (+${days} days).`,
          deepLinkType: "PROFILE_SUBSCRIPTION",
          deepLinkId: "status",
          bypassPreferences: true,
        });

        return jsonResponse({ ok: true });
      }

      // 4. Subscription Plans & Regional Pricing
      case "list_plans_admin": {
        const denied = requirePerm("plans");
        if (denied) return denied;
        const [{ data: plans }, { data: regionalPricing }] = await Promise.all([
          supabase.from("beyond_subscription_plans").select("*").order("sort_order"),
          supabase.from("beyond_regional_pricing").select("*").order("country_code"),
        ]);
        return jsonResponse({ plans: plans ?? [], regionalPricing: regionalPricing ?? [] });
      }

      case "upsert_plan": {
        const denied = requirePerm("plans");
        if (denied) return denied;
        const planKey = String(body?.planKey ?? "").trim();
        if (!planKey) return jsonResponse({ error: "Missing planKey" }, 400);

        const row = {
          plan_key: planKey,
          title: String(body?.title ?? planKey),
          duration_months: Math.max(1, Number(body?.durationMonths ?? 1) || 1),
          duration_days: Math.max(1, Number(body?.durationDays ?? 30) || 30),
          price_usd: Math.max(0, Number(body?.priceUsd ?? 5)),
          price_mru: Math.max(0, Number(body?.priceMru ?? 150)),
          discount_percent: Math.min(100, Math.max(0, Number(body?.discountPercent ?? 0))),
          promo_label: body?.promoLabel ? String(body.promoLabel) : null,
          trial_days: Math.max(0, Number(body?.trialDays ?? 0) || 0),
          is_active: body?.isActive !== false,
          sort_order: Number(body?.sortOrder ?? 10) || 10,
          updated_at: new Date().toISOString(),
        };
        const { data, error } = await supabase
          .from("beyond_subscription_plans")
          .upsert(row, { onConflict: "plan_key" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPSERT_PLAN", "plan", planKey, row);
        return jsonResponse({ ok: true, plan: data });
      }

      case "upsert_regional_pricing": {
        const denied = requirePerm("plans");
        if (denied) return denied;
        const countryCode = String(body?.countryCode ?? "").trim().toUpperCase();
        const planKey = String(body?.planKey ?? "").trim();
        const currencyCode = String(body?.currencyCode ?? "USD").trim().toUpperCase();
        const amount = Math.max(0, Number(body?.amount ?? 0));
        if (!countryCode || !planKey) return jsonResponse({ error: "Missing countryCode or planKey" }, 400);

        const { data, error } = await supabase
          .from("beyond_regional_pricing")
          .upsert({
            country_code: countryCode,
            currency_code: currencyCode,
            plan_key: planKey,
            amount,
            is_active: body?.isActive !== false,
            updated_at: new Date().toISOString(),
          }, { onConflict: "country_code,plan_key" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPSERT_REGIONAL_PRICING", "pricing", `${countryCode}:${planKey}`, {
          currencyCode,
          amount,
        });
        return jsonResponse({ ok: true, regionalPricing: data });
      }

      // 5. Payments & Bankily Verification + Card Providers
      case "list_payments": {
        const denied = requirePerm("payments");
        if (denied) return denied;
        const statusFilter = String(body?.status ?? "ALL").toUpperCase();

        let query = supabase
          .from("beyond_bankily_payments")
          .select("*, beyond_users(email, display_name, handle)")
          .order("created_at", { ascending: false })
          .limit(60);
        if (statusFilter !== "ALL") {
          query = query.eq("status", statusFilter);
        }

        const [{ data: bankilyRows }, { data: cardProviders }, { data: cardTx }] = await Promise.all([
          query,
          supabase.from("beyond_card_payment_providers").select("*"),
          supabase.from("beyond_card_transactions").select("*").order("created_at", { ascending: false }).limit(30),
        ]);

        const enrichedPayments = await Promise.all(
          (bankilyRows ?? []).map(async (p: any) => {
            let signedPreviewUrl: string | null = null;
            if (p.screenshot_path) {
              const { data: signed } = await supabase.storage
                .from("payment-proofs")
                .createSignedUrl(p.screenshot_path, 900);
              signedPreviewUrl = signed?.signedUrl ?? null;
            }
            return { ...p, screenshot_preview_url: signedPreviewUrl };
          })
        );

        return jsonResponse({
          bankilyPayments: enrichedPayments,
          cardProviders: cardProviders ?? [],
          cardTransactions: cardTx ?? [],
        });
      }

      case "review_bankily_payment": {
        const denied = requirePerm("payments");
        if (denied) return denied;
        const paymentId = String(body?.paymentId ?? "").trim();
        const decision = String(body?.decision ?? "").toUpperCase(); // APPROVE_DIRECT | APPROVE_CODE | REJECT | REQUEST_MORE_PROOF
        const adminNote = String(body?.adminNote ?? "").trim() || null;

        const { data: payment } = await supabase
          .from("beyond_bankily_payments")
          .select("*")
          .eq("id", paymentId)
          .maybeSingle();
        if (!payment) return jsonResponse({ error: "Payment not found" }, 404);
        if (payment.status === "APPROVED") {
          return jsonResponse({ error: "Payment has already been approved" }, 409);
        }

        const nowIso = new Date().toISOString();
        const { data: plan } = await supabase
          .from("beyond_subscription_plans")
          .select("*")
          .eq("plan_key", payment.plan_key)
          .maybeSingle();
        const durationDays = Number(plan?.duration_days ?? 30);

        let generatedCode: string | null = null;
        let nextStatus = "PENDING";

        if (decision === "APPROVE_DIRECT") {
          nextStatus = "APPROVED";
          await grantSubscriptionDuration(supabase, {
            userId: payment.user_id,
            planKey: payment.plan_key,
            durationDays,
            source: "BANKILY",
            paidAmount: Number(payment.amount_expected),
            currency: payment.currency,
            isPaidQualifying: Number(plan?.duration_months ?? 1) >= 1,
            notes: `Bankily ${payment.reference_code} approved`,
          });
          await processQualifyingPurchaseReferral(
            supabase,
            payment.user_id,
            payment.plan_key,
            payment.id
          );
          await dispatchPushToUsers(supabase, {
            userIds: [payment.user_id],
            categoryKey: "payment",
            dedupePrefix: `bankily_app_${payment.id}`,
            title: "Bankily Payment Approved!",
            body: `Your ${plan?.title ?? payment.plan_key} Premium subscription is now active.`,
            deepLinkType: "PROFILE_SUBSCRIPTION",
            deepLinkId: "active",
            bypassPreferences: true,
          });
        } else if (decision === "APPROVE_CODE" || decision === "APPROVE_GENERATE_CODE") {
          nextStatus = "APPROVED";
          generatedCode = generateCryptoCode("BYND", 3, 4);
          await supabase.from("beyond_redemption_codes").insert({
            code: generatedCode,
            plan_key: payment.plan_key,
            duration_days: durationDays,
            code_type: "PAYMENT_APPROVED",
            linked_payment_id: payment.id,
            created_by: verified.email,
          });
          await dispatchPushToUsers(supabase, {
            userIds: [payment.user_id],
            categoryKey: "payment",
            dedupePrefix: `bankily_code_${payment.id}`,
            title: "Your Premium Code is Ready!",
            body: `Payment ${payment.reference_code} approved. Redeem code ${generatedCode} in Profile.`,
            deepLinkType: "PROFILE_REDEEM",
            deepLinkId: generatedCode,
            bypassPreferences: true,
          });
        } else if (decision === "REJECT") {
          nextStatus = "REJECTED";
          await dispatchPushToUsers(supabase, {
            userIds: [payment.user_id],
            categoryKey: "payment",
            dedupePrefix: `bankily_rej_${payment.id}`,
            title: "Bankily Payment Not Approved",
            body: adminNote ?? `Submission ${payment.reference_code} could not be verified.`,
            deepLinkType: "PROFILE_SUBSCRIPTION",
            deepLinkId: "bankily",
            bypassPreferences: true,
          });
        } else if (decision === "REQUEST_MORE_PROOF") {
          nextStatus = "NEEDS_MORE_PROOF";
          await dispatchPushToUsers(supabase, {
            userIds: [payment.user_id],
            categoryKey: "payment",
            dedupePrefix: `bankily_more_${payment.id}_${Date.now()}`,
            title: "Additional Proof Needed",
            body: adminNote ?? `Please re-submit a clearer receipt for reference ${payment.reference_code}.`,
            deepLinkType: "PROFILE_SUBSCRIPTION",
            deepLinkId: "bankily",
            bypassPreferences: true,
          });
        } else {
          return jsonResponse({ error: "Invalid review decision" }, 400);
        }

        const { data: updated, error } = await supabase
          .from("beyond_bankily_payments")
          .update({
            status: nextStatus,
            admin_note: adminNote,
            generated_code: generatedCode,
            reviewed_by: verified.email,
            reviewed_at: nowIso,
            updated_at: nowIso,
          })
          .eq("id", paymentId)
          .select("*")
          .single();
        if (error) throw error;

        await writeAuditLog(supabase, verified, access.roleName, `BANKILY_${decision}`, "payment", paymentId, {
          referenceCode: payment.reference_code,
          generatedCode,
          adminNote,
        });

        return jsonResponse({ ok: true, payment: updated, generatedCode });
      }

      case "upsert_card_provider": {
        const denied = requirePerm("payments");
        if (denied) return denied;
        const providerKey = String(body?.providerKey ?? "stripe").trim().toLowerCase();
        const { data, error } = await supabase
          .from("beyond_card_payment_providers")
          .upsert({
            provider_key: providerKey,
            display_name: String(body?.displayName ?? providerKey),
            is_enabled: Boolean(body?.isEnabled),
            mode: body?.mode === "LIVE" ? "LIVE" : "TEST",
            checkout_url_template: body?.checkoutUrlTemplate ? String(body.checkoutUrlTemplate) : null,
            updated_at: new Date().toISOString(),
          }, { onConflict: "provider_key" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPSERT_CARD_PROVIDER", "card_provider", providerKey, {
          isEnabled: Boolean(body?.isEnabled),
          mode: body?.mode,
        });
        return jsonResponse({ ok: true, provider: data });
      }

      case "update_payment_settings": {
        if (!hasAdminPermission(access, "payments") && !hasAdminPermission(access, "global_config")) {
          return forbiddenResponse("Missing permission: payments");
        }
        const { data: existingCfg } = await supabase
          .from("beyond_global_config")
          .select("*")
          .eq("id", "default")
          .maybeSingle();

        const updatePayload: Record<string, unknown> = {
          ...(existingCfg ?? {}),
          id: "default",
          updated_at: new Date().toISOString(),
        };
        if (typeof body?.bankily_enabled === "boolean") updatePayload.bankily_enabled = body.bankily_enabled;
        if (typeof body?.card_payments_enabled === "boolean") updatePayload.card_payments_enabled = body.card_payments_enabled;
        if (typeof body?.card_payment_link === "string") updatePayload.card_payment_link = body.card_payment_link.trim();
        if (typeof body?.whatsapp_number === "string") updatePayload.whatsapp_number = body.whatsapp_number.trim();
        if (Array.isArray(body?.payment_methods_config)) {
          updatePayload.payment_methods_config = body.payment_methods_config;
          const bankilyRow = body.payment_methods_config.find(
            (m: any) => String(m?.method_key ?? "").toLowerCase() === "bankily"
          );
          if (bankilyRow?.phone) {
            updatePayload.bankily_phone = String(bankilyRow.phone).trim();
          }
          if (bankilyRow?.account_name) {
            updatePayload.bankily_account_name = String(bankilyRow.account_name).trim();
          }
          if (bankilyRow?.instructions) {
            updatePayload.bankily_instructions = String(bankilyRow.instructions).trim();
          }
        }
        const { data, error } = await supabase
          .from("beyond_global_config")
          .upsert(updatePayload, { onConflict: "id" })
          .select("*")
          .single();
        if (error) {
          return jsonResponse({ error: extractErrorMessage(error) }, 400);
        }
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_PAYMENT_SETTINGS", "global_config", "default", {
          bankily_enabled: updatePayload.bankily_enabled,
          card_payments_enabled: updatePayload.card_payments_enabled,
          methods_count: Array.isArray(updatePayload.payment_methods_config) ? updatePayload.payment_methods_config.length : 0,
        });
        return jsonResponse({ ok: true, globalConfig: data });
      }

      // 6. Referrals & Rewards Management
      case "list_referrals_admin": {
        const denied = requirePerm("referrals");
        if (denied) return denied;
        const [{ data: configs }, { data: referrals }, { data: rewards }] = await Promise.all([
          supabase.from("beyond_referral_config").select("*").order("plan_key"),
          supabase.from("beyond_referrals").select("*").order("created_at", { ascending: false }).limit(80),
          supabase.from("beyond_referral_rewards").select("*").order("created_at", { ascending: false }).limit(80),
        ]);
        return jsonResponse({
          referralConfigs: configs ?? [],
          referrals: referrals ?? [],
          rewards: rewards ?? [],
        });
      }

      case "update_referral_config": {
        const denied = requirePerm("referrals");
        if (denied) return denied;
        const planKey = String(body?.planKey ?? "").trim();
        const { data, error } = await supabase
          .from("beyond_referral_config")
          .upsert({
            plan_key: planKey,
            inviter_reward_type: String(body?.inviterRewardType ?? "PERCENT_DISCOUNT"),
            inviter_reward_value: Math.max(0, Number(body?.inviterRewardValue ?? 0)),
            milestone_threshold: Math.max(1, Number(body?.milestoneThreshold ?? 1) || 1),
            invited_discount_percent: Math.min(100, Math.max(0, Number(body?.invitedDiscountPercent ?? 0))),
            invited_bonus_days: Math.max(0, Number(body?.invitedBonusDays ?? 0) || 0),
            is_active: body?.isActive !== false,
            updated_at: new Date().toISOString(),
          }, { onConflict: "plan_key" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_REFERRAL_CONFIG", "referral_config", planKey, body);
        return jsonResponse({ ok: true, config: data });
      }

      case "reverse_referral": {
        const denied = requirePerm("referrals");
        if (denied) return denied;
        const referralId = String(body?.referralId ?? "").trim();
        const flagFraud = body?.flagFraud === true;
        const reason = String(body?.reason ?? "Reversed by admin").trim();
        const nextStatus = flagFraud ? "FLAGGED_FRAUD" : "REVERSED";

        const nowIso = new Date().toISOString();
        await supabase
          .from("beyond_referrals")
          .update({ status: nextStatus, fraud_reason: reason, reversed_at: nowIso })
          .eq("id", referralId);
        await supabase
          .from("beyond_referral_rewards")
          .update({ status: "REVERSED" })
          .eq("referral_id", referralId)
          .eq("status", "AVAILABLE");

        await writeAuditLog(supabase, verified, access.roleName, `REFERRAL_${nextStatus}`, "referral", referralId, { reason });
        return jsonResponse({ ok: true });
      }

      // 7. Redemption Codes
      case "list_codes": {
        const denied = requirePerm("codes");
        if (denied) return denied;
        const q = String(body?.query ?? "").trim().toUpperCase();
        let query = supabase
          .from("beyond_redemption_codes")
          .select("*")
          .order("created_at", { ascending: false })
          .limit(80);
        if (q) query = query.ilike("code", `%${q}%`);
        const { data } = await query;
        return jsonResponse({ codes: data ?? [] });
      }

      case "generate_codes": {
        const denied = requirePerm("codes");
        if (denied) return denied;
        const planKey = String(body?.planKey ?? "1_month");
        const count = Math.max(1, Math.min(50, Number(body?.count ?? 1) || 1));
        const codeType = String(body?.codeType ?? "PROMO");
        const campaignName = String(body?.campaignName ?? "").trim() || null;
        const expiresInDays = Number(body?.expiresInDays ?? 0);

        const { data: plan } = await supabase
          .from("beyond_subscription_plans")
          .select("duration_days")
          .eq("plan_key", planKey)
          .maybeSingle();
        const durationDays = Number(body?.durationDays ?? plan?.duration_days ?? 30);
        const expiresAt = expiresInDays > 0
          ? new Date(Date.now() + expiresInDays * 86_400_000).toISOString()
          : null;

        const rows = Array.from({ length: count }, () => ({
          code: generateCryptoCode("BYND", 3, 4),
          plan_key: planKey,
          duration_days: durationDays,
          code_type: codeType,
          campaign_name: campaignName,
          expires_at: expiresAt,
          created_by: verified.email,
        }));

        const { data, error } = await supabase
          .from("beyond_redemption_codes")
          .insert(rows)
          .select("*");
        if (error) throw error;

        await writeAuditLog(supabase, verified, access.roleName, "GENERATE_CODES", "redemption_code", planKey, {
          count,
          codeType,
          campaignName,
        });
        return jsonResponse({ ok: true, codes: data ?? [] });
      }

      case "revoke_code": {
        const denied = requirePerm("codes");
        if (denied) return denied;
        const code = String(body?.code ?? "").trim().toUpperCase();
        const { data, error } = await supabase
          .from("beyond_redemption_codes")
          .update({ is_revoked: true })
          .eq("code", code)
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "REVOKE_CODE", "redemption_code", code, {});
        return jsonResponse({ ok: true, code: data });
      }

      // 8. Feature Permissions & Per-User Overrides
      case "list_features": {
        const denied = requirePerm("features");
        if (denied) return denied;
        const { data } = await supabase.from("beyond_feature_permissions").select("*").order("feature_key");
        return jsonResponse({ features: data ?? [] });
      }

      case "update_feature_permission": {
        const denied = requirePerm("features");
        if (denied) return denied;
        const featureKey = String(body?.featureKey ?? "").trim();
        const { data, error } = await supabase
          .from("beyond_feature_permissions")
          .upsert({
            feature_key: featureKey,
            label: String(body?.label ?? featureKey),
            description: String(body?.description ?? ""),
            access_tier: String(body?.accessTier ?? "FREE").toUpperCase(),
            is_globally_enabled: body?.isGloballyEnabled !== false,
            rollout_percent: Math.min(100, Math.max(0, Number(body?.rolloutPercent ?? 100))),
            updated_at: new Date().toISOString(),
          }, { onConflict: "feature_key" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_FEATURE_PERM", "feature", featureKey, body);
        return jsonResponse({ ok: true, feature: data });
      }

      case "set_user_feature_override": {
        const denied = requirePerm("features") && requirePerm("users");
        if (denied && !hasAdminPermission(access, "users") && !hasAdminPermission(access, "features")) {
          return forbiddenResponse("Missing feature/user permission");
        }
        const userId = String(body?.userId ?? "").trim();
        const featureKey = String(body?.featureKey ?? "").trim();
        if (body?.clear === true) {
          await supabase
            .from("beyond_user_feature_overrides")
            .delete()
            .eq("user_id", userId)
            .eq("feature_key", featureKey);
        } else {
          await supabase.from("beyond_user_feature_overrides").upsert({
            user_id: userId,
            feature_key: featureKey,
            granted: Boolean(body?.granted),
            reason: String(body?.reason ?? "").trim() || null,
            granted_by: verified.email,
            updated_at: new Date().toISOString(),
          }, { onConflict: "user_id,feature_key" });
        }
        await writeAuditLog(supabase, verified, access.roleName, "USER_FEATURE_OVERRIDE", "user", userId, {
          featureKey,
          granted: body?.granted,
          clear: Boolean(body?.clear),
        });
        return jsonResponse({ ok: true });
      }

      // 9. Notifications & Campaigns
      case "list_notifications_admin": {
        const denied = requirePerm("notifications");
        if (denied) return denied;
        const [{ data: campaigns }, { data: automation }, { data: recentHistory }] = await Promise.all([
          supabase.from("beyond_notification_campaigns").select("*").order("created_at", { ascending: false }).limit(40),
          supabase.from("beyond_notification_automation_config").select("*").order("category_key"),
          supabase.from("beyond_notification_history").select("*").order("sent_at", { ascending: false }).limit(40),
        ]);
        return jsonResponse({
          campaigns: campaigns ?? [],
          automationConfig: automation ?? [],
          recentHistory: recentHistory ?? [],
        });
      }

      case "update_notification_automation": {
        const denied = requirePerm("notifications");
        if (denied) return denied;
        const categoryKey = String(body?.categoryKey ?? "").trim();
        const { data, error } = await supabase
          .from("beyond_notification_automation_config")
          .update({
            is_enabled: Boolean(body?.isEnabled),
            default_lead_minutes: Math.max(0, Number(body?.defaultLeadMinutes ?? 45)),
            max_per_day: Math.max(1, Number(body?.maxPerDay ?? 3)),
            cooldown_minutes: Math.max(0, Number(body?.cooldownMinutes ?? 60)),
            updated_at: new Date().toISOString(),
          })
          .eq("category_key", categoryKey)
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_NOTIF_AUTOMATION", "notification_category", categoryKey, body);
        return jsonResponse({ ok: true, config: data });
      }

      case "create_and_send_campaign": {
        const denied = requirePerm("notifications");
        if (denied) return denied;
        const title = String(body?.title ?? "").trim();
        const msgBody = String(body?.body ?? "").trim();
        if (!title || !msgBody) return jsonResponse({ error: "Title and message required" }, 400);

        const rawAud = String(body?.targetAudience ?? "ALL").toUpperCase();
        const targetAudience = rawAud === "SPECIFIC_USER" ? "USER" : rawAud;
        const targetUserId = body?.targetUserId ? String(body.targetUserId).trim() : null;
        const deepLinkType = String(body?.deepLinkType ?? "HOME");
        const deepLinkId = body?.deepLinkId ? String(body.deepLinkId) : undefined;
        const sendNow = body?.sendNow !== false;
        const scheduledFor = body?.scheduledFor ? String(body.scheduledFor) : null;

        const status = sendNow ? "SENT" : (scheduledFor ? "SCHEDULED" : "DRAFT");
        const { data: camp, error } = await supabase
          .from("beyond_notification_campaigns")
          .insert({
            title,
            body: msgBody,
            target_audience: targetAudience,
            target_user_id: targetUserId,
            deep_link_type: deepLinkType,
            deep_link_id: deepLinkId ?? null,
            scheduled_for: scheduledFor,
            status,
            created_by: verified.email,
            sent_at: sendNow ? new Date().toISOString() : null,
          })
          .select("*")
          .single();
        if (error) throw error;

        let stats = { sent: 0, queued: 0, deliveredTotal: 0, skipped: 0, failed: 0, fcmConfigured: false };
        if (sendNow) {
          let recipientIds: string[] = [];
          if ((targetAudience === "USER" || targetAudience === "SPECIFIC_USER") && targetUserId) {
            recipientIds = [targetUserId];
          } else {
            const { data: allUsers } = await supabase
              .from("beyond_users")
              .select("user_id")
              .eq("account_status", "ACTIVE");
            const allIds = (allUsers ?? []).map((u: any) => String(u.user_id));

            if (targetAudience === "PREMIUM" || targetAudience === "FREE") {
              const { data: actSubs } = await supabase
                .from("beyond_user_subscriptions")
                .select("user_id")
                .in("status", ["ACTIVE", "TRIAL"])
                .gt("expires_at", new Date().toISOString());
              const premSet = new Set((actSubs ?? []).map((s: any) => String(s.user_id)));
              recipientIds = targetAudience === "PREMIUM"
                ? allIds.filter((id) => premSet.has(id))
                : allIds.filter((id) => !premSet.has(id));
            } else {
              recipientIds = allIds;
            }
          }

          if (verified.userId && !recipientIds.includes(verified.userId)) {
            recipientIds.push(verified.userId);
          }

          stats = await dispatchPushToUsers(supabase, {
            userIds: recipientIds,
            categoryKey: "admin_campaign",
            dedupePrefix: `camp_${camp.id}`,
            title,
            body: msgBody,
            deepLinkType,
            deepLinkId,
            bypassPreferences: true,
          });

          await supabase
            .from("beyond_notification_campaigns")
            .update({ sent_count: stats.deliveredTotal, failed_count: stats.failed })
            .eq("id", camp.id);
        }

        await writeAuditLog(supabase, verified, access.roleName, "NOTIFICATION_CAMPAIGN", "campaign", camp.id, {
          title,
          targetAudience,
          sendNow,
          stats,
        });
        return jsonResponse({ ok: true, campaign: camp, deliveryStats: stats });
      }

      case "cancel_campaign": {
        const denied = requirePerm("notifications");
        if (denied) return denied;
        const campaignId = String(body?.campaignId ?? "").trim();
        await supabase
          .from("beyond_notification_campaigns")
          .update({ status: "CANCELLED" })
          .eq("id", campaignId)
          .in("status", ["DRAFT", "SCHEDULED"]);
        await writeAuditLog(supabase, verified, access.roleName, "CANCEL_CAMPAIGN", "campaign", campaignId, {});
        return jsonResponse({ ok: true });
      }

      // 10. Global App Controls & Announcements
      case "get_global_controls": {
        const denied = requirePerm("global_config");
        if (denied) return denied;
        const [{ data: globalConfig }, { data: announcements }, { data: versionPolicy }] = await Promise.all([
          supabase.from("beyond_global_config").select("*").eq("id", "default").maybeSingle(),
          supabase.from("beyond_announcements").select("*").order("created_at", { ascending: false }).limit(20),
          supabase.from("beyond_app_version_policies").select("*").eq("platform", "android").maybeSingle(),
        ]);
        return jsonResponse({ globalConfig, announcements: announcements ?? [], versionPolicy });
      }

      case "update_global_config": {
        const denied = requirePerm("global_config");
        if (denied) return denied;
        const cfg = body?.config ?? body;
        const { data: existingCfg } = await supabase
          .from("beyond_global_config")
          .select("*")
          .eq("id", "default")
          .maybeSingle();

        const payload: Record<string, unknown> = {
          ...(existingCfg ?? {}),
          id: "default",
          maintenance_mode: Boolean(cfg.maintenance_mode ?? existingCfg?.maintenance_mode),
          maintenance_message: String(cfg.maintenance_message ?? existingCfg?.maintenance_message ?? "Beyond is under maintenance."),
          bankily_enabled: cfg.bankily_enabled !== undefined ? cfg.bankily_enabled !== false : (existingCfg?.bankily_enabled !== false),
          bankily_phone: String(cfg.bankily_phone ?? existingCfg?.bankily_phone ?? "26749039"),
          bankily_account_name: String(cfg.bankily_account_name ?? existingCfg?.bankily_account_name ?? "Beyond"),
          bankily_instructions: String(cfg.bankily_instructions ?? existingCfg?.bankily_instructions ?? ""),
          whatsapp_number: String(cfg.whatsapp_number ?? existingCfg?.whatsapp_number ?? "+22226749039"),
          whatsapp_business_enabled: Boolean(cfg.whatsapp_business_enabled ?? existingCfg?.whatsapp_business_enabled),
          card_payments_enabled: Boolean(cfg.card_payments_enabled ?? existingCfg?.card_payments_enabled),
          card_payment_link: String(cfg.card_payment_link ?? existingCfg?.card_payment_link ?? "").trim(),
          referrals_enabled: cfg.referrals_enabled !== undefined ? cfg.referrals_enabled !== false : (existingCfg?.referrals_enabled !== false),
          promo_banner_enabled: Boolean(cfg.promo_banner_enabled ?? existingCfg?.promo_banner_enabled),
          promo_banner_title: String(cfg.promo_banner_title ?? existingCfg?.promo_banner_title ?? ""),
          promo_banner_subtitle: String(cfg.promo_banner_subtitle ?? existingCfg?.promo_banner_subtitle ?? ""),
          sections_config: cfg.sections_config ?? existingCfg?.sections_config ?? {
            live_tv: true, football: true, movies: true, anime: true, manga: true, downloads: true, smart_remote: true,
          },
          updated_at: new Date().toISOString(),
        };
        if (Array.isArray(cfg.payment_methods_config)) {
          payload.payment_methods_config = cfg.payment_methods_config;
        }
        if (cfg.free_content_config && typeof cfg.free_content_config === "object") {
          payload.free_content_config = cfg.free_content_config;
        }
        if (Array.isArray(cfg.addons_config)) {
          payload.addons_config = cfg.addons_config;
        }
        if (typeof cfg.app_icon_url === "string") {
          payload.app_icon_url = cfg.app_icon_url.trim();
        }
        if (cfg.store_links_config && typeof cfg.store_links_config === "object") {
          payload.store_links_config = cfg.store_links_config;
        }
        if (cfg.channels_patch_config && typeof cfg.channels_patch_config === "object") {
          payload.channels_patch_config = cfg.channels_patch_config;
        }
        if (cfg.website_integration_config && typeof cfg.website_integration_config === "object") {
          const sanitizedSite = sanitizeWebsiteIntegrationConfig(
            cfg.website_integration_config,
            existingCfg?.website_integration_config
          );
          payload.website_integration_config = sanitizedSite.config;
          payload.native_live_enabled = sanitizedSite.nativeLiveEnabled;
        } else if (typeof cfg.native_live_enabled === "boolean") {
          payload.native_live_enabled = cfg.native_live_enabled;
        }
        const { data, error } = await supabase
          .from("beyond_global_config")
          .upsert(payload, { onConflict: "id" })
          .select("*")
          .single();
        if (error) {
          return jsonResponse({ error: extractErrorMessage(error) }, 400);
        }
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_GLOBAL_CONFIG", "global_config", "default", {
          updatedAt: payload.updated_at,
        });
        return jsonResponse({ ok: true, globalConfig: data });
      }

      case "update_channels_and_patch": {
        if (!hasAdminPermission(access, "global_config") && !hasAdminPermission(access, "features")) {
          return forbiddenResponse("Missing permission: global_config or features");
        }
        const { data: existingCfg } = await supabase
          .from("beyond_global_config")
          .select("*")
          .eq("id", "default")
          .maybeSingle();

        const existingPatch = existingCfg?.channels_patch_config ?? {};
        const incomingPatch = body?.channels_patch_config ?? {};
        const prevVersion = Number(existingPatch?.patch_version ?? 0) || 0;
        const requestedVersion = Number(incomingPatch?.patch_version ?? 0) || 0;
        const nextVersion = requestedVersion > prevVersion ? requestedVersion : prevVersion + 1;
        const nowIso = new Date().toISOString();
        const mergedPatch = {
          patch_version: nextVersion,
          title: String(incomingPatch?.title ?? "Beyond Live & Features Patch").trim(),
          notes: String(incomingPatch?.notes ?? "").trim(),
          feature_highlights: Array.isArray(incomingPatch?.feature_highlights) ? incomingPatch.feature_highlights : [],
          channel_overrides: Array.isArray(incomingPatch?.channel_overrides) ? incomingPatch.channel_overrides : [],
          playlists: Array.isArray(incomingPatch?.playlists) ? incomingPatch.playlists : [],
          published_at: nowIso,
        };

        const updatePayload: Record<string, unknown> = {
          ...(existingCfg ?? {}),
          id: "default",
          channels_patch_config: mergedPatch,
          updated_at: nowIso,
        };
        const { data, error } = await supabase
          .from("beyond_global_config")
          .upsert(updatePayload, { onConflict: "id" })
          .select("*")
          .single();
        if (error) {
          return jsonResponse({ error: extractErrorMessage(error) }, 400);
        }

        const notifyUsers = body?.notifyUsers === true;
        let deliveryStats = { sent: 0, queued: 0, deliveredTotal: 0, skipped: 0, failed: 0, fcmConfigured: false };
        if (notifyUsers) {
          const notifTitle = mergedPatch.title || `New Beyond Update v${nextVersion}`;
          const notifBody = mergedPatch.notes || "New channels, playlists, and features are ready to install inside Beyond.";
          const { data: camp } = await supabase
            .from("beyond_notification_campaigns")
            .insert({
              title: notifTitle,
              body: notifBody,
              target_audience: "ALL",
              deep_link_type: "PATCH_UPDATE",
              deep_link_id: String(nextVersion),
              status: "SENT",
              created_by: verified.email,
              sent_at: nowIso,
            })
            .select("*")
            .maybeSingle();

          const { data: allUsers } = await supabase
            .from("beyond_users")
            .select("user_id")
            .eq("account_status", "ACTIVE");
          const recipientIds = Array.from(new Set([
            ...(allUsers ?? []).map((u: any) => String(u.user_id)),
            ...(verified.userId ? [verified.userId] : []),
          ]));

          if (recipientIds.length > 0) {
            deliveryStats = await dispatchPushToUsers(supabase, {
              userIds: recipientIds,
              categoryKey: "admin_campaign",
              dedupePrefix: `patch_${nextVersion}_${Date.now()}`,
              title: notifTitle,
              body: notifBody,
              deepLinkType: "PATCH_UPDATE",
              deepLinkId: String(nextVersion),
              bypassPreferences: true,
            });
            if (camp?.id) {
              await supabase
                .from("beyond_notification_campaigns")
                .update({ sent_count: deliveryStats.deliveredTotal, failed_count: deliveryStats.failed })
                .eq("id", camp.id);
            }
          }
        }

        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_CHANNELS_PATCH", "global_config", "default", {
          patchVersion: nextVersion,
          overridesCount: mergedPatch.channel_overrides.length,
          playlistsCount: mergedPatch.playlists.length,
          notifyUsers,
        });
        return jsonResponse({ ok: true, globalConfig: data, patch: mergedPatch, deliveryStats });
      }

      case "update_free_content_and_addons": {
        if (!hasAdminPermission(access, "global_config") && !hasAdminPermission(access, "features")) {
          return forbiddenResponse("Missing permission: global_config or features");
        }
        const { data: existingCfg } = await supabase
          .from("beyond_global_config")
          .select("*")
          .eq("id", "default")
          .maybeSingle();
        const updatePayload: Record<string, unknown> = {
          ...(existingCfg ?? {}),
          id: "default",
          updated_at: new Date().toISOString(),
        };
        if (body?.free_content_config && typeof body.free_content_config === "object") {
          updatePayload.free_content_config = body.free_content_config;
        }
        if (Array.isArray(body?.addons_config)) {
          updatePayload.addons_config = body.addons_config;
        }
        const { data, error } = await supabase
          .from("beyond_global_config")
          .upsert(updatePayload, { onConflict: "id" })
          .select("*")
          .single();
        if (error) {
          return jsonResponse({ error: extractErrorMessage(error) }, 400);
        }
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_PAYWALL_AND_ADDONS", "global_config", "default", updatePayload);
        return jsonResponse({ ok: true, globalConfig: data });
      }

      case "get_website_integration": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "global_config") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms or global_config");
        }
        const { data: globalConfig, error } = await supabase
          .from("beyond_global_config")
          .select("id,native_live_enabled,website_integration_config,updated_at")
          .eq("id", "default")
          .maybeSingle();
        if (error) return jsonResponse({ error: extractErrorMessage(error) }, 400);
        return jsonResponse({
          ok: true,
          native_live_enabled: globalConfig?.native_live_enabled !== false,
          website_integration_config: globalConfig?.website_integration_config ?? {},
        });
      }

      case "update_website_integration": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "global_config") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms or global_config");
        }
        const { data: existingCfg } = await supabase
          .from("beyond_global_config")
          .select("*")
          .eq("id", "default")
          .maybeSingle();

        const rawWebsite = body?.website_integration_config ?? body?.websiteIntegration ?? body;
        const sanitized = sanitizeWebsiteIntegrationConfig(rawWebsite, existingCfg?.website_integration_config);
        const nowIso = new Date().toISOString();
        const updatePayload: Record<string, unknown> = {
          ...(existingCfg ?? {}),
          id: "default",
          native_live_enabled: sanitized.nativeLiveEnabled,
          website_integration_config: sanitized.config,
          updated_at: nowIso,
        };
        const { data, error } = await supabase
          .from("beyond_global_config")
          .upsert(updatePayload, { onConflict: "id" })
          .select("*")
          .single();
        if (error) {
          return jsonResponse({ error: extractErrorMessage(error) }, 400);
        }
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_WEBSITE_INTEGRATION", "global_config", "default", {
          enabled: sanitized.config.enabled,
          nativeLiveEnabled: sanitized.nativeLiveEnabled,
          websiteUrl: sanitized.config.website_url,
          displayName: sanitized.config.display_name,
          shareFgCodeWithUsers: sanitized.config.share_fg_code_with_users,
          allowUserFgCode: sanitized.config.allow_user_fg_code,
          adBlockEnabled: sanitized.config.ad_block_enabled,
          popupBlockEnabled: sanitized.config.popup_block_enabled,
          hasFgCode: Boolean(sanitized.config.fg_code),
        });
        return jsonResponse({
          ok: true,
          globalConfig: data,
          website_integration_config: data?.website_integration_config ?? sanitized.config,
        });
      }

      case "delete_website_integration": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "global_config") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms or global_config");
        }
        const { data: existingCfg } = await supabase
          .from("beyond_global_config")
          .select("*")
          .eq("id", "default")
          .maybeSingle();
        const preserveNativeLive = body?.preserveNativeLive !== undefined
          ? Boolean(body.preserveNativeLive)
          : (existingCfg?.native_live_enabled !== false);
        const nowIso = new Date().toISOString();
        const clearedConfig = {
          enabled: false,
          native_live_tv_enabled: preserveNativeLive,
          website_url: "",
          display_name: "",
          logo_url: "",
          fg_code: "",
          share_fg_code_with_users: true,
          allow_user_fg_code: false,
          ad_block_enabled: true,
          popup_block_enabled: true,
          updated_at: nowIso,
        };
        const { data, error } = await supabase
          .from("beyond_global_config")
          .upsert({
            ...(existingCfg ?? {}),
            id: "default",
            native_live_enabled: preserveNativeLive,
            website_integration_config: clearedConfig,
            updated_at: nowIso,
          }, { onConflict: "id" })
          .select("*")
          .single();
        if (error) {
          return jsonResponse({ error: extractErrorMessage(error) }, 400);
        }
        await writeAuditLog(supabase, verified, access.roleName, "DELETE_WEBSITE_INTEGRATION", "global_config", "default", {
          preserveNativeLive,
        });
        return jsonResponse({
          ok: true,
          globalConfig: data,
          website_integration_config: clearedConfig,
        });
      }

      case "upsert_announcement": {
        const denied = requirePerm("global_config");
        if (denied) return denied;
        const payload = {
          title: String(body?.title ?? "").trim(),
          body: String(body?.body ?? "").trim(),
          cta_label: body?.ctaLabel ? String(body.ctaLabel) : null,
          cta_route: body?.ctaRoute ? String(body.ctaRoute) : null,
          target_tier: String(body?.targetTier ?? "ALL").toUpperCase(),
          is_active: body?.isActive !== false,
          created_by: verified.email,
        };
        const { data, error } = await supabase.from("beyond_announcements").insert(payload).select("*").single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "CREATE_ANNOUNCEMENT", "announcement", data.id, payload);
        return jsonResponse({ ok: true, announcement: data });
      }

      case "toggle_announcement": {
        const denied = requirePerm("global_config");
        if (denied) return denied;
        const id = String(body?.id ?? "");
        await supabase.from("beyond_announcements").update({ is_active: Boolean(body?.isActive) }).eq("id", id);
        await writeAuditLog(supabase, verified, access.roleName, "TOGGLE_ANNOUNCEMENT", "announcement", id, { isActive: Boolean(body?.isActive) });
        return jsonResponse({ ok: true });
      }

      // 11. App Versions & Updates
      case "update_app_version_policy": {
        const denied = requirePerm("app_versions");
        if (denied) return denied;
        const payload = {
          platform: "android",
          min_supported_version_code: Math.max(1, Number(body?.minSupportedVersionCode ?? 1) || 1),
          min_supported_version_name: String(body?.minSupportedVersionName ?? "1.0"),
          latest_version_code: Math.max(1, Number(body?.latestVersionCode ?? 1) || 1),
          latest_version_name: String(body?.latestVersionName ?? "1.0"),
          update_title: String(body?.updateTitle ?? "Update Available"),
          update_notes: String(body?.updateNotes ?? ""),
          download_url: body?.downloadUrl ? String(body.downloadUrl) : null,
          force_update: Boolean(body?.forceUpdate),
          updated_at: new Date().toISOString(),
        };
        const { data, error } = await supabase
          .from("beyond_app_version_policies")
          .upsert(payload, { onConflict: "platform" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPDATE_VERSION_POLICY", "app_version", "android", payload);
        return jsonResponse({ ok: true, versionPolicy: data });
      }

      // 12. Admin Roles & Security
      case "list_admin_roles": {
        const denied = requirePerm("roles");
        if (denied) return denied;
        const { data } = await supabase.from("beyond_admin_roles").select("*").order("created_at");
        return jsonResponse({ roles: data ?? [] });
      }

      case "upsert_admin_role": {
        const denied = requirePerm("roles");
        if (denied) return denied;
        if (!access.isOwner) {
          return forbiddenResponse("Only the Owner can modify admin or staff roles");
        }
        const targetEmail = String(body?.email ?? "").trim().toLowerCase();
        if (!targetEmail || isOwnerEmail(targetEmail)) {
          return jsonResponse({ error: "Cannot overwrite owner role or blank email" }, 400);
        }
        const roleName = String(body?.roleName ?? "CUSTOMER_SUPPORT").toUpperCase();
        if (roleName === "OWNER") {
          return forbiddenResponse("Staff cannot be elevated to OWNER");
        }

        const perms = body?.permissions ?? {};
        const displayName = String(body?.displayName ?? "").trim() || null;
        const whatsappNumber = String(body?.whatsappNumber ?? "").trim() || null;
        const notes = String(body?.notes ?? "").trim() || null;
        const { data, error } = await supabase
          .from("beyond_admin_roles")
          .upsert({
            email: targetEmail,
            display_name: displayName,
            whatsapp_number: whatsappNumber,
            notes,
            role_name: roleName,
            permissions: perms,
            is_active: body?.isActive !== false,
            assigned_by: verified.email,
            updated_at: new Date().toISOString(),
          }, { onConflict: "email" })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "UPSERT_STAFF_ROLE", "admin_role", targetEmail, {
          roleName,
          displayName,
          whatsappNumber,
          perms,
        });
        return jsonResponse({ ok: true, role: data });
      }

      case "remove_admin_role": {
        const denied = requirePerm("roles");
        if (denied) return denied;
        if (!access.isOwner) return forbiddenResponse("Only Owner can remove staff roles");
        const targetEmail = String(body?.email ?? "").trim().toLowerCase();
        if (isOwnerEmail(targetEmail)) return forbiddenResponse("Owner role cannot be removed");
        await supabase.from("beyond_admin_roles").delete().eq("email", targetEmail);
        await writeAuditLog(supabase, verified, access.roleName, "REMOVE_STAFF_ROLE", "admin_role", targetEmail, {});
        return jsonResponse({ ok: true });
      }

      // 13. System Activity & Audit Logs
      case "list_audit_logs": {
        const denied = requirePerm("audit_logs");
        if (denied) return denied;
        const { data } = await supabase
          .from("beyond_audit_logs")
          .select("*")
          .order("created_at", { ascending: false })
          .limit(100);
        return jsonResponse({ auditLogs: data ?? [] });
      }

      // 14. Centralized Playlist Manager
      case "admin_list_playlists": {
        if (!hasAdminPermission(access, "playlist_manager") && !hasAdminPermission(access, "channels_cms")) {
          return forbiddenResponse("Missing permission: playlist_manager");
        }
        const { data, error } = await supabase
          .from("playlists")
          .select("*")
          .order("updated_at", { ascending: false })
          .order("name");
        if (error) throw error;
        return jsonResponse({ playlists: data ?? [] });
      }

      case "admin_get_playlist_detail": {
        if (!hasAdminPermission(access, "playlist_manager") && !hasAdminPermission(access, "channels_cms")) {
          return forbiddenResponse("Missing permission: playlist_manager");
        }
        const playlistId = String(body?.playlistId ?? "").trim();
        if (!playlistId) return jsonResponse({ error: "Missing playlistId" }, 400);

        const { data: playlist, error: pErr } = await supabase
          .from("playlists")
          .select("*")
          .eq("id", playlistId)
          .maybeSingle();
        if (pErr) throw pErr;
        if (!playlist) return jsonResponse({ error: "Playlist not found" }, 404);

        const channels: any[] = [];
        let pageStart = 0;
        const pageSize = 1000;
        while (true) {
          const { data: batch, error: chErr } = await supabase
            .from("playlist_channels")
            .select("*")
            .eq("playlist_id", playlistId)
            .order("channel_order", { ascending: true })
            .order("channel_name", { ascending: true })
            .range(pageStart, pageStart + pageSize - 1);
          if (chErr) throw chErr;
          if (!batch || batch.length === 0) break;
          channels.push(...batch);
          if (batch.length < pageSize) break;
          pageStart += pageSize;
        }

        return jsonResponse({ playlist, channels });
      }

      case "admin_upload_playlist_asset": {
        if (
          !hasAdminPermission(access, "playlist_manager") &&
          !hasAdminPermission(access, "channels_cms") &&
          !hasAdminPermission(access, "global_config")
        ) {
          return forbiddenResponse("Missing permission: playlist_manager or channels_cms");
        }
        const assetType = String(body?.assetType ?? "logo").trim().toLowerCase();
        const fileNameRaw = String(body?.fileName ?? "upload").trim().replace(/[^a-zA-Z0-9._-]/g, "_");

        if (assetType === "logo" || assetType === "channel_logo" || assetType === "website_logo") {
          const base64Data = String(body?.base64Data ?? "").trim();
          const decoded = base64Data ? decodeValidatedPlaylistLogoBase64(base64Data) : null;
          if (!decoded) {
            return jsonResponse({ error: "Invalid image. Provide a valid JPG, PNG, or WEBP under 5 MB." }, 400);
          }
          const folder = assetType === "channel_logo"
            ? "channels"
            : assetType === "website_logo"
            ? "websites"
            : "playlists";
          const objectPath = `${folder}/${Date.now()}_${crypto.randomUUID().slice(0, 8)}.${decoded.ext}`;
          const { error: upErr } = await supabase.storage
            .from("cms-media")
            .upload(objectPath, decoded.bytes, { contentType: decoded.mime, upsert: true });
          if (upErr) throw upErr;
          const { data: pubData } = supabase.storage.from("cms-media").getPublicUrl(objectPath);
          return jsonResponse({
            ok: true,
            assetType,
            publicUrl: pubData?.publicUrl ?? "",
            storagePath: `cms-media/${objectPath}`,
          });
        }

        if (assetType === "m3u") {
          const rawContent = String(body?.rawContent ?? "");
          const base64Data = String(body?.base64Data ?? "").trim();
          let bytes: Uint8Array;
          if (rawContent) {
            bytes = new TextEncoder().encode(rawContent);
          } else if (base64Data) {
            const cleanB64 = base64Data.includes(",") ? base64Data.split(",").pop()! : base64Data;
            const bin = atob(cleanB64);
            bytes = new Uint8Array(bin.length);
            for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
          } else {
            return jsonResponse({ error: "Missing playlist file content" }, 400);
          }

          if (bytes.length === 0 || bytes.length > 5 * 1024 * 1024) {
            return jsonResponse({ error: "Playlist file must be non-empty and under 5 MB" }, 400);
          }
          const sampleText = new TextDecoder().decode(bytes.slice(0, Math.min(bytes.length, 4096))).trimStart();
          if (!sampleText.includes("#EXTM3U") && !sampleText.includes("#EXTINF") && !sampleText.includes("http")) {
            return jsonResponse({ error: "File does not look like a valid M3U/M3U8 playlist" }, 400);
          }

          const ext = fileNameRaw.toLowerCase().endsWith(".m3u8") ? "m3u8" : "m3u";
          const objectPath = `sources/${Date.now()}_${crypto.randomUUID().slice(0, 8)}.${ext}`;
          const { error: upErr } = await supabase.storage
            .from("playlist-files")
            .upload(objectPath, bytes, { contentType: "application/x-mpegurl", upsert: true });
          if (upErr) throw upErr;
          return jsonResponse({
            ok: true,
            assetType: "m3u",
            storagePath: `playlist-files/${objectPath}`,
            byteSize: bytes.length,
          });
        }

        return jsonResponse({ error: `Unsupported playlist assetType: ${assetType}` }, 400);
      }

      case "admin_save_playlist": {
        if (!hasAdminPermission(access, "playlist_manager") && !hasAdminPermission(access, "channels_cms")) {
          return forbiddenResponse("Missing permission: playlist_manager");
        }
        const rawId = String(body?.id ?? "").trim();
        const name = String(body?.name ?? "").trim();
        if (!name) return jsonResponse({ error: "Playlist name is required" }, 400);

        const description = String(body?.description ?? "").trim();
        const logoUrl = validateOptionalHttpUrl(String(body?.logoUrl ?? ""));
        const category = String(body?.category ?? "General").trim() || "General";
        const isActive = body?.isActive !== false;
        const isPublished = body?.isPublished === true;
        const sourceFileUrl = String(body?.sourceFileUrl ?? "").trim();
        const relayBaseUrl = validateOptionalHttpUrl(String(body?.relayBaseUrl ?? ""));
        const nowIso = new Date().toISOString();

        const hasChannelsPayload = Array.isArray(body?.channels);
        const rawChannels: any[] = hasChannelsPayload ? body.channels : [];
        const sanitizedChannels: any[] = [];
        for (let idx = 0; idx < rawChannels.length; idx++) {
          const item = rawChannels[idx] ?? {};
          const chName = String(item?.channelName ?? item?.channel_name ?? "").trim();
          const streamUrl = String(item?.streamUrl ?? item?.stream_url ?? "").trim();
          if (!chName || !streamUrl) continue;
          const rawPlayerType = String(item?.playerType ?? item?.player_type ?? "NATIVE").trim().toUpperCase();
          const playerType = rawPlayerType === "WEB" ? "WEB" : "NATIVE";
          const validation = validatePlaylistStreamUrl(streamUrl, playerType);
          if (!validation.ok) {
            return jsonResponse(
              { error: `Invalid stream for "${chName}": ${validation.reason}` },
              400
            );
          }
          const relayUrl = validateOptionalHttpUrl(String(item?.relayUrl ?? item?.relay_url ?? ""));
          const rawAudioStreamUrl = String(item?.audioStreamUrl ?? item?.audio_stream_url ?? "").trim();
          let audioStreamUrl = "";
          if (rawAudioStreamUrl) {
            const audioValidation = validatePlaylistStreamUrl(rawAudioStreamUrl, "NATIVE");
            if (!audioValidation.ok) {
              return jsonResponse(
                { error: `Invalid audio stream for "${chName}": ${audioValidation.reason}` },
                400
              );
            }
            audioStreamUrl = rawAudioStreamUrl;
          }
          const chLogo = validateOptionalHttpUrl(String(item?.logoUrl ?? item?.logo_url ?? ""));
          const chCategory = String(item?.category ?? category).trim() || category;
          const fmtRaw = String(item?.streamFormat ?? item?.stream_format ?? validation.detectedFormat).trim().toUpperCase();
          const streamFormat =
            fmtRaw === "DASH" ||
            fmtRaw === "TS" ||
            fmtRaw === "HLS" ||
            fmtRaw === "WEB" ||
            fmtRaw === "AUDIO" ||
            fmtRaw === "MP4" ||
            fmtRaw === "RTMP" ||
            fmtRaw === "RTSP"
              ? fmtRaw
              : validation.detectedFormat;
          const tvgId = String(item?.tvgId ?? item?.tvg_id ?? "").trim();
          const importStatus = String(
            item?.importStatus ?? item?.import_status ?? (playerType === "WEB" ? "SUPPORTED_WEBPAGE" : "DIRECT_STREAM")
          ).trim().slice(0, 60);
          const statusReason = String(item?.statusReason ?? item?.status_reason ?? "").trim().slice(0, 240);
          const chActive = item?.isActive !== false && item?.is_active !== false;
          const chOrder = Number.isFinite(Number(item?.channelOrder ?? item?.channel_order))
            ? Number(item?.channelOrder ?? item?.channel_order)
            : idx;

          sanitizedChannels.push({
            channel_name: chName.slice(0, 200),
            stream_url: streamUrl,
            audio_stream_url: audioStreamUrl,
            relay_url: relayUrl,
            logo_url: chLogo,
            category: chCategory.slice(0, 100),
            stream_format: streamFormat,
            player_type: playerType,
            import_status: importStatus,
            status_reason: statusReason,
            tvg_id: tvgId.slice(0, 160),
            user_agent: "",
            referer: "",
            channel_order: chOrder,
            is_active: chActive,
            updated_at: nowIso,
          });
        }

        let existingCount = 0;
        if (rawId && !hasChannelsPayload) {
          const { count } = await supabase
            .from("playlist_channels")
            .select("id", { count: "exact", head: true })
            .eq("playlist_id", rawId)
            .eq("is_active", true);
          existingCount = count ?? 0;
        }

        const activeChannelCount = hasChannelsPayload
          ? sanitizedChannels.filter((c) => c.is_active).length
          : existingCount;

        const playlistPayload: Record<string, unknown> = {
          name: name.slice(0, 160),
          description: description.slice(0, 1000),
          logo_url: logoUrl,
          category: category.slice(0, 100),
          is_active: isActive,
          is_published: isPublished,
          source_file_url: sourceFileUrl.slice(0, 500),
          relay_base_url: relayBaseUrl,
          channel_count: activeChannelCount,
          updated_at: nowIso,
        };
        if (rawId) {
          playlistPayload.id = rawId;
        }

        const { data: savedPlaylist, error: saveErr } = await supabase
          .from("playlists")
          .upsert(playlistPayload, { onConflict: "id" })
          .select("*")
          .single();
        if (saveErr) throw saveErr;

        const playlistId = String(savedPlaylist.id);
        if (hasChannelsPayload) {
          const { error: delErr } = await supabase
            .from("playlist_channels")
            .delete()
            .eq("playlist_id", playlistId);
          if (delErr) throw delErr;

          const chunkSize = 250;
          for (let i = 0; i < sanitizedChannels.length; i += chunkSize) {
            const batch = sanitizedChannels.slice(i, i + chunkSize).map((ch) => ({
              ...ch,
              playlist_id: playlistId,
            }));
            const { error: insErr } = await supabase
              .from("playlist_channels")
              .insert(batch);
            if (insErr) throw insErr;
          }
        }

        await writeAuditLog(
          supabase,
          verified,
          access.roleName,
          isPublished ? "PLAYLIST_PUBLISHED" : "PLAYLIST_SAVED",
          "playlist",
          playlistId,
          { name, category, isActive, isPublished, channelCount: activeChannelCount }
        );

        return jsonResponse({
          ok: true,
          playlist: savedPlaylist,
          channelCount: activeChannelCount,
          totalStoredChannels: hasChannelsPayload ? sanitizedChannels.length : undefined,
        });
      }

      case "admin_toggle_playlist_state": {
        if (!hasAdminPermission(access, "playlist_manager") && !hasAdminPermission(access, "channels_cms")) {
          return forbiddenResponse("Missing permission: playlist_manager");
        }
        const playlistId = String(body?.playlistId ?? "").trim();
        if (!playlistId) return jsonResponse({ error: "Missing playlistId" }, 400);

        const patch: Record<string, unknown> = { updated_at: new Date().toISOString() };
        if (typeof body?.isActive === "boolean") patch.is_active = body.isActive;
        if (typeof body?.isPublished === "boolean") patch.is_published = body.isPublished;

        const { data, error } = await supabase
          .from("playlists")
          .update(patch)
          .eq("id", playlistId)
          .select("*")
          .single();
        if (error) throw error;

        await writeAuditLog(supabase, verified, access.roleName, "PLAYLIST_STATE_UPDATED", "playlist", playlistId, patch);
        return jsonResponse({ ok: true, playlist: data });
      }

      case "admin_delete_playlist": {
        if (!hasAdminPermission(access, "playlist_manager") && !hasAdminPermission(access, "channels_cms")) {
          return forbiddenResponse("Missing permission: playlist_manager");
        }
        const playlistId = String(body?.playlistId ?? "").trim();
        if (!playlistId) return jsonResponse({ error: "Missing playlistId" }, 400);

        const { error } = await supabase.from("playlists").delete().eq("id", playlistId);
        if (error) throw error;

        await writeAuditLog(supabase, verified, access.roleName, "PLAYLIST_DELETED", "playlist", playlistId, {});
        return jsonResponse({ ok: true });
      }

      // 15. Dynamic Stream Resolver & Server Monitoring Controls
      case "resolver_get_overview": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, overview });
      }

      case "resolver_test_server": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const serverId = String(body?.serverId ?? "").trim();
        let targetUrl = String(body?.streamUrl ?? "").trim();
        let audioUrl = String(body?.audioUrl ?? "").trim();
        let referer = String(body?.referer ?? "").trim();
        let userAgent = String(body?.userAgent ?? "").trim();
        let headers: Record<string, unknown> = (body?.headers && typeof body.headers === "object") ? body.headers : {};
        let playerTypeHint = body?.playerTypeHint ? String(body.playerTypeHint) : undefined;

        if (serverId && !targetUrl) {
          const { data: src } = await supabase
            .from("beyond_managed_channel_sources")
            .select("*")
            .eq("id", serverId)
            .maybeSingle();
          if (!src) return jsonResponse({ error: "Server source not found" }, 404);
          targetUrl = String(src.stream_url);
          audioUrl = String(src.audio_url ?? "");
          referer = String(src.referer ?? "");
          userAgent = String(src.user_agent ?? "");
          headers = src.headers_json ?? {};
          playerTypeHint = String(src.stream_type ?? "").toUpperCase() === "WEB" ? "WEB" : "NATIVE";
        }

        const result = await inspectAndResolveServerSource({
          sourceUrl: targetUrl,
          audioUrl,
          referer,
          userAgent,
          headers,
          playerTypeHint,
        });
        return jsonResponse({ ok: true, result });
      }

      case "resolver_refresh_server": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const serverId = String(body?.serverId ?? "").trim();
        if (!serverId) return jsonResponse({ error: "Missing serverId" }, 400);
        const { data: src, error } = await supabase
          .from("beyond_managed_channel_sources")
          .select("*")
          .eq("id", serverId)
          .maybeSingle();
        if (error || !src) return jsonResponse({ error: "Server not found" }, 404);

        const outcome = await resolveServerWithCoalescing(supabase, {
          serverRow: src,
          triggerType: "ADMIN_FORCE",
          requestedBy: verified.email,
          forceRefresh: true,
        });
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_REFRESH_SERVER", "channel_source", serverId, {
          ok: outcome.ok,
          healthStatus: outcome.healthStatus,
          error: outcome.error,
        });
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: outcome.ok, outcome, overview });
      }

      case "resolver_refresh_all": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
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
          const outs = await Promise.all(
            slice.map((s: any) =>
              resolveServerWithCoalescing(supabase, {
                serverRow: s,
                triggerType: "ADMIN_FORCE",
                requestedBy: verified.email,
                forceRefresh: true,
              })
            )
          );
          for (const o of outs) {
            if (o.ok) succeeded++;
            else failed++;
          }
        }
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_REFRESH_ALL", "channel_sources", "all", {
          total: rows.length,
          succeeded,
          failed,
        });
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, total: rows.length, succeeded, failed, overview });
      }

      case "resolver_update_server_config": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const serverId = String(body?.serverId ?? "").trim();
        if (!serverId) return jsonResponse({ error: "Missing serverId" }, 400);
        const patch: Record<string, unknown> = { updated_at: new Date().toISOString() };
        if (typeof body?.isEnabled === "boolean") patch.is_enabled = body.isEnabled;
        if (typeof body?.autoFallbackEnabled === "boolean") patch.auto_fallback_enabled = body.autoFallbackEnabled;
        if (Number.isFinite(Number(body?.priorityOrder))) patch.priority_order = Math.max(0, Math.trunc(Number(body.priorityOrder)));
        if (Number.isFinite(Number(body?.retryLimit))) patch.retry_limit = Math.min(5, Math.max(1, Math.trunc(Number(body.retryLimit))));

        const { data: updated, error } = await supabase
          .from("beyond_managed_channel_sources")
          .update(patch)
          .eq("id", serverId)
          .select("*")
          .single();
        if (error) throw error;
        await bumpCmsVersion(supabase);
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_UPDATE_SERVER_CONFIG", "channel_source", serverId, patch);
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, server: updated, overview });
      }

      case "resolver_record_playlist_import": {
        if (!hasAdminPermission(access, "playlist_manager") && !hasAdminPermission(access, "channels_cms")) {
          return forbiddenResponse("Missing permission: playlist_manager");
        }
        const { data, error } = await supabase
          .from("beyond_playlist_imports")
          .insert({
            playlist_id: body?.playlistId ? String(body.playlistId).trim() : null,
            file_name: String(body?.fileName ?? "playlist.m3u").slice(0, 200),
            imported_by: verified.email,
            total_entries: Math.max(0, Math.trunc(Number(body?.totalEntries ?? 0))),
            imported_channels: Math.max(0, Math.trunc(Number(body?.importedChannels ?? 0))),
            grouped_channels: Math.max(0, Math.trunc(Number(body?.groupedChannels ?? 0))),
            server_variants_count: Math.max(0, Math.trunc(Number(body?.serverVariantsCount ?? 0))),
            duplicate_count: Math.max(0, Math.trunc(Number(body?.duplicateCount ?? 0))),
            rejected_count: Math.max(0, Math.trunc(Number(body?.rejectedCount ?? 0))),
            summary_json: (body?.summary && typeof body.summary === "object") ? body.summary : {},
          })
          .select("*")
          .single();
        if (error) throw error;
        await writeAuditLog(supabase, verified, access.roleName, "BULK_M3U_IMPORT_RECORDED", "playlist_import", String(data.id), {
          fileName: body?.fileName,
          importedChannels: body?.importedChannels,
          groupedChannels: body?.groupedChannels,
        });
        return jsonResponse({ ok: true, importRecord: data });
      }

      case "resolver_save_channel_pages": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const channelIdInput = String(body?.channelId ?? "").trim();
        const name = String(body?.name ?? "").trim();
        if (!name) return jsonResponse({ error: "Channel name is required" }, 400);

        const logoUrl = validateOptionalHttpUrl(String(body?.logoUrl ?? ""));
        const categoryName = String(body?.categoryName ?? "Live").trim() || "Live";
        const language = String(body?.language ?? "Arabic").trim() || "Arabic";
        const isPublished = body?.isPublished !== false;
        const inspectNow = body?.inspectNow !== false;
        const targetPlaylistIdInput = String(body?.playlistId ?? "").trim();
        const targetPlaylistNameInput = String(body?.playlistName ?? "").trim();

        const rawServers: any[] = Array.isArray(body?.servers) ? body.servers : [];
        if (rawServers.length === 0) {
          return jsonResponse({ error: "Add at least 1 website server link for this channel" }, 400);
        }

        const cleanedServers: Array<{
          id?: string;
          label: string;
          pageUrl: string;
          referer: string;
          userAgent: string;
          priorityOrder: number;
          isEnabled: boolean;
          autoFallbackEnabled: boolean;
          sourceKind: string;
        }> = [];

        for (let i = 0; i < rawServers.length; i++) {
          const item = rawServers[i] ?? {};
          const pageUrl = String(item?.pageUrl ?? item?.streamUrl ?? "").trim();
          if (!pageUrl) continue;
          const urlCheck = validatePublicHttpUrl(pageUrl);
          if (!urlCheck.ok) {
            return jsonResponse(
              { error: `Invalid Server ${i + 1} URL: ${urlCheck.reason}` },
              400
            );
          }
          const srvId = String(item?.id ?? "").trim() || undefined;
          const label = String(item?.label ?? "").trim() || `Server ${cleanedServers.length + 1}`;
          const referer = validateOptionalHttpUrl(String(item?.referer ?? ""));
          const userAgent = String(item?.userAgent ?? "").trim().slice(0, 300);
          const priorityOrder = Number.isFinite(Number(item?.priorityOrder))
            ? Math.max(0, Math.trunc(Number(item.priorityOrder)))
            : cleanedServers.length;
          const sourceKind = String(item?.sourceKind ?? "WEBPAGE").trim().toUpperCase() === "DIRECT_STREAM"
            ? "DIRECT_STREAM"
            : "WEBPAGE";
          cleanedServers.push({
            id: srvId,
            label: label.slice(0, 80),
            pageUrl,
            referer,
            userAgent,
            priorityOrder,
            isEnabled: item?.isEnabled !== false,
            autoFallbackEnabled: item?.autoFallbackEnabled !== false,
            sourceKind,
          });
        }

        if (cleanedServers.length === 0) {
          return jsonResponse({ error: "Add at least 1 valid website URL (http:// or https://)" }, 400);
        }

        // Resolve or create CMS category
        let categoryId: string | null = null;
        const catSlug = makeSafeCategorySlug(categoryName);
        const { data: existingCat } = await supabase
          .from("beyond_channel_categories")
          .select("id")
          .eq("slug", catSlug)
          .maybeSingle();
        if (existingCat?.id) {
          categoryId = String(existingCat.id);
        } else {
          const { data: createdCat } = await supabase
            .from("beyond_channel_categories")
            .insert({ slug: catSlug, name: categoryName.slice(0, 80), is_enabled: true })
            .select("id")
            .maybeSingle();
          if (createdCat?.id) categoryId = String(createdCat.id);
        }

        const nowIso = new Date().toISOString();
        const channelKey = makeSafeChannelKey(name, body?.channelKey);
        const chPayload: Record<string, unknown> = {
          channel_key: channelKey,
          name: name.slice(0, 140),
          logo_url: logoUrl,
          category_id: categoryId,
          language: language.slice(0, 40),
          is_published: isPublished,
          is_enabled: true,
          updated_at: nowIso,
        };

        const { data: savedChannel, error: chErr } = channelIdInput
          ? await supabase
              .from("beyond_managed_channels")
              .update(chPayload)
              .eq("id", channelIdInput)
              .select("*")
              .single()
          : await supabase
              .from("beyond_managed_channels")
              .upsert(chPayload, { onConflict: "channel_key" })
              .select("*")
              .single();
        if (chErr) throw chErr;

        const savedChannelId = String(savedChannel.id);

        // Sync servers list on this channel (preserve existing IDs if editing, remove omitted ones)
        const { data: existingSources } = await supabase
          .from("beyond_managed_channel_sources")
          .select("id,stream_url")
          .eq("channel_id", savedChannelId);

        const keptIds = new Set<string>();
        const savedSourceRows: any[] = [];

        for (let idx = 0; idx < cleanedServers.length; idx++) {
          const srv = cleanedServers[idx];
          const existingMatch =
            (srv.id ? (existingSources ?? []).find((e: any) => String(e.id) === srv.id) : null) ??
            (existingSources ?? []).find((e: any) => String(e.stream_url).trim() === srv.pageUrl);

          const srvRowPayload = {
            channel_id: savedChannelId,
            label: srv.label,
            stream_url: srv.pageUrl,
            stream_type: "HLS",
            source_kind: srv.sourceKind,
            referer: srv.referer,
            user_agent: srv.userAgent,
            priority_order: idx,
            is_enabled: srv.isEnabled,
            auto_fallback_enabled: srv.autoFallbackEnabled,
            updated_at: nowIso,
          };

          if (existingMatch?.id) {
            keptIds.add(String(existingMatch.id));
            const { data: updatedSrv, error: upErr } = await supabase
              .from("beyond_managed_channel_sources")
              .update(srvRowPayload)
              .eq("id", existingMatch.id)
              .select("*")
              .single();
            if (upErr) throw upErr;
            savedSourceRows.push(updatedSrv);
          } else {
            const { data: insertedSrv, error: insErr } = await supabase
              .from("beyond_managed_channel_sources")
              .insert(srvRowPayload)
              .select("*")
              .single();
            if (insErr) throw insErr;
            keptIds.add(String(insertedSrv.id));
            savedSourceRows.push(insertedSrv);
          }
        }

        const removedIds = (existingSources ?? [])
          .map((e: any) => String(e.id))
          .filter((id) => !keptIds.has(id));
        if (removedIds.length > 0) {
          await supabase
            .from("beyond_managed_channel_sources")
            .delete()
            .in("id", removedIds);
        }

        // Inspect all enabled server website pages right now so stream URLs + headers are ready globally
        const serverResults: any[] = [];
        let primaryResolvedPlayback: any = null;
        if (inspectNow) {
          for (const srvRow of savedSourceRows) {
            if (srvRow.is_enabled === false) continue;
            const res = await resolveServerWithCoalescing(supabase, {
              serverRow: srvRow,
              triggerType: "ADMIN_FORCE",
              requestedBy: verified.email,
              forceRefresh: true,
            });
            serverResults.push({
              serverId: srvRow.id,
              label: srvRow.label,
              ok: res.ok,
              healthStatus: res.healthStatus,
              resolvedUrl: res.resolvedPlayback?.resolved_url ?? null,
              error: res.error ?? null,
            });
            if (!primaryResolvedPlayback && res.ok && res.resolvedPlayback) {
              primaryResolvedPlayback = res.resolvedPlayback;
            }
          }
        }

        // Optionally link / publish into a Managed Playlist (e.g. "Beyond Streams")
        let linkedPlaylist: any = null;
        if (targetPlaylistIdInput || targetPlaylistNameInput) {
          if (targetPlaylistIdInput) {
            const { data: pl } = await supabase
              .from("playlists")
              .select("*")
              .eq("id", targetPlaylistIdInput)
              .maybeSingle();
            linkedPlaylist = pl;
          }
          if (!linkedPlaylist && targetPlaylistNameInput) {
            const { data: existingPl } = await supabase
              .from("playlists")
              .select("*")
              .ilike("name", targetPlaylistNameInput)
              .limit(1)
              .maybeSingle();
            if (existingPl) {
              linkedPlaylist = existingPl;
            } else {
              const { data: createdPl, error: plErr } = await supabase
                .from("playlists")
                .insert({
                  name: targetPlaylistNameInput.slice(0, 160),
                  description: "Auto-synced live channels powered by Beyond Sync",
                  logo_url: logoUrl,
                  category: categoryName.slice(0, 100),
                  is_active: true,
                  is_published: true,
                  channel_count: 1,
                  updated_at: nowIso,
                })
                .select("*")
                .single();
              if (plErr) throw plErr;
              linkedPlaylist = createdPl;
            }
          }

          if (linkedPlaylist?.id) {
            const playlistId = String(linkedPlaylist.id);
            const effectiveUrl = primaryResolvedPlayback?.resolved_url || cleanedServers[0].pageUrl;
            const effectiveAudio = primaryResolvedPlayback?.resolved_audio_url || "";
            const effectiveFormat = primaryResolvedPlayback?.stream_format || "HLS";
            const effectivePlayerType = primaryResolvedPlayback?.player_type || "NATIVE";
            const effectiveReferer = String(
              primaryResolvedPlayback?.headers_json?.["Referer"] ?? cleanedServers[0].referer ?? ""
            );
            const effectiveUa = String(
              primaryResolvedPlayback?.headers_json?.["User-Agent"] ?? cleanedServers[0].userAgent ?? ""
            );

            const { data: existingPlCh } = await supabase
              .from("playlist_channels")
              .select("id")
              .eq("playlist_id", playlistId)
              .or(`tvg_id.eq.${channelKey},channel_name.ilike.${name.replace(/[,%()]/g, " ").trim()}`)
              .limit(1)
              .maybeSingle();

            if (existingPlCh?.id) {
              await supabase
                .from("playlist_channels")
                .update({
                  channel_name: name.slice(0, 200),
                  stream_url: effectiveUrl,
                  audio_stream_url: effectiveAudio,
                  logo_url: logoUrl,
                  category: categoryName.slice(0, 100),
                  stream_format: effectiveFormat,
                  player_type: effectivePlayerType,
                  tvg_id: channelKey.slice(0, 160),
                  referer: effectiveReferer,
                  user_agent: effectiveUa,
                  import_status: primaryResolvedPlayback ? "DIRECT_STREAM" : "SUPPORTED_WEBPAGE",
                  status_reason: `Beyond Sync (${cleanedServers.length} server${cleanedServers.length > 1 ? "s" : ""})`,
                  is_active: true,
                  updated_at: nowIso,
                })
                .eq("id", existingPlCh.id);
            } else {
              const { count: curCount } = await supabase
                .from("playlist_channels")
                .select("id", { count: "exact", head: true })
                .eq("playlist_id", playlistId);
              await supabase
                .from("playlist_channels")
                .insert({
                  playlist_id: playlistId,
                  channel_name: name.slice(0, 200),
                  stream_url: effectiveUrl,
                  audio_stream_url: effectiveAudio,
                  logo_url: logoUrl,
                  category: categoryName.slice(0, 100),
                  stream_format: effectiveFormat,
                  player_type: effectivePlayerType,
                  tvg_id: channelKey.slice(0, 160),
                  referer: effectiveReferer,
                  user_agent: effectiveUa,
                  import_status: primaryResolvedPlayback ? "DIRECT_STREAM" : "SUPPORTED_WEBPAGE",
                  status_reason: `Beyond Sync (${cleanedServers.length} server${cleanedServers.length > 1 ? "s" : ""})`,
                  channel_order: curCount ?? 0,
                  is_active: true,
                  updated_at: nowIso,
                });
            }

            const { count: nextTotal } = await supabase
              .from("playlist_channels")
              .select("id", { count: "exact", head: true })
              .eq("playlist_id", playlistId)
              .eq("is_active", true);
            await supabase
              .from("playlists")
              .update({
                channel_count: nextTotal ?? 1,
                is_active: true,
                is_published: true,
                updated_at: nowIso,
              })
              .eq("id", playlistId);
          }
        }

        await bumpCmsVersion(supabase);
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_CHANNEL_PAGES_SAVED", "channel", savedChannelId, {
          name,
          serverCount: savedSourceRows.length,
          playlistId: linkedPlaylist?.id ?? null,
        });

        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({
          ok: true,
          channel: savedChannel,
          serverResults,
          playlist: linkedPlaylist,
          overview,
        });
      }

      case "resolver_add_server_page": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const channelId = String(body?.channelId ?? "").trim();
        const pageUrl = String(body?.pageUrl ?? "").trim();
        if (!channelId || !pageUrl) {
          return jsonResponse({ error: "Channel ID and server website URL are required" }, 400);
        }
        const urlCheck = validatePublicHttpUrl(pageUrl);
        if (!urlCheck.ok) {
          return jsonResponse({ error: urlCheck.reason }, 400);
        }

        const { data: existing } = await supabase
          .from("beyond_managed_channel_sources")
          .select("id,priority_order")
          .eq("channel_id", channelId)
          .order("priority_order", { ascending: false });

        const nextOrder = (existing?.[0]?.priority_order ?? -1) + 1;
        const label = String(body?.label ?? "").trim() || `Server ${(existing?.length ?? 0) + 1}`;
        const referer = validateOptionalHttpUrl(String(body?.referer ?? ""));
        const userAgent = String(body?.userAgent ?? "").trim().slice(0, 300);

        const { data: insertedSrv, error: insErr } = await supabase
          .from("beyond_managed_channel_sources")
          .insert({
            channel_id: channelId,
            label: label.slice(0, 80),
            stream_url: pageUrl,
            stream_type: "HLS",
            source_kind: "WEBPAGE",
            referer,
            user_agent: userAgent,
            priority_order: nextOrder,
            is_enabled: true,
            auto_fallback_enabled: true,
            updated_at: new Date().toISOString(),
          })
          .select("*")
          .single();
        if (insErr) throw insErr;

        const outcome = await resolveServerWithCoalescing(supabase, {
          serverRow: insertedSrv,
          triggerType: "ADMIN_FORCE",
          requestedBy: verified.email,
          forceRefresh: true,
        });

        await bumpCmsVersion(supabase);
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_ADD_SERVER_PAGE", "channel_source", String(insertedSrv.id), {
          channelId,
          label,
          ok: outcome.ok,
        });
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, server: insertedSrv, outcome, overview });
      }

      case "resolver_delete_server": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const serverId = String(body?.serverId ?? "").trim();
        if (!serverId) return jsonResponse({ error: "Missing serverId" }, 400);
        const { error } = await supabase
          .from("beyond_managed_channel_sources")
          .delete()
          .eq("id", serverId);
        if (error) throw error;
        await bumpCmsVersion(supabase);
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_DELETE_SERVER", "channel_source", serverId, {});
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, overview });
      }

      case "resolver_delete_channel": {
        if (!hasAdminPermission(access, "channels_cms") && !hasAdminPermission(access, "playlist_manager")) {
          return forbiddenResponse("Missing permission: channels_cms");
        }
        const channelId = String(body?.channelId ?? "").trim();
        if (!channelId) return jsonResponse({ error: "Missing channelId" }, 400);
        const { error } = await supabase
          .from("beyond_managed_channels")
          .delete()
          .eq("id", channelId);
        if (error) throw error;
        await bumpCmsVersion(supabase);
        await writeAuditLog(supabase, verified, access.roleName, "RESOLVER_DELETE_CHANNEL", "channel", channelId, {});
        const overview = await getResolverDashboardOverview(supabase);
        return jsonResponse({ ok: true, overview });
      }

      default:
        return jsonResponse({ error: `Unknown admin action: ${action}` }, 400);
    }
  } catch (err) {
    return jsonResponse({ error: extractErrorMessage(err) }, 500);
  }
});
