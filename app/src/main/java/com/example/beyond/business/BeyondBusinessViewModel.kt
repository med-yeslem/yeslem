package com.example.beyond.business

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.beyond.notifications.BeyondFirebaseMessagingService
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BeyondBusinessViewModel(application: Application) : AndroidViewModel(application) {

    private val safeHandler = CoroutineExceptionHandler { _, _ -> }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch(safeHandler) {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statusMessage.value = t.message
            }
        }
    }

    val repository = BeyondBusinessRepository(application.applicationContext)
    val state: StateFlow<BeyondBootstrapState> = repository.state
    val installedPatchVersion: StateFlow<Int> = repository.installedPatchVersion
    val userWebsiteFgCode: StateFlow<String> = repository.userWebsiteFgCode

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun postStatusMessage(message: String) {
        val clean = message.trim()
        if (clean.isNotBlank() && clean != "[object Object]") {
            _statusMessage.value = clean
        }
    }

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _latestBankilySubmitResult = MutableStateFlow<BankilySubmitResult?>(null)
    val latestBankilySubmitResult: StateFlow<BankilySubmitResult?> = _latestBankilySubmitResult.asStateFlow()

    // Admin Control Centre StateFlows
    private val _isAdminBusy = MutableStateFlow(false)
    val isAdminBusy: StateFlow<Boolean> = _isAdminBusy.asStateFlow()

    private val _adminOverview = MutableStateFlow<AdminOverviewAnalytics?>(null)
    val adminOverview: StateFlow<AdminOverviewAnalytics?> = _adminOverview.asStateFlow()

    private val _adminUsers = MutableStateFlow<List<AdminUserSummary>>(emptyList())
    val adminUsers: StateFlow<List<AdminUserSummary>> = _adminUsers.asStateFlow()

    private val _selectedAdminUserDetail = MutableStateFlow<AdminUserDetail?>(null)
    val selectedAdminUserDetail: StateFlow<AdminUserDetail?> = _selectedAdminUserDetail.asStateFlow()

    private val _adminPayments = MutableStateFlow<List<BankilyPaymentSubmission>>(emptyList())
    val adminPayments: StateFlow<List<BankilyPaymentSubmission>> = _adminPayments.asStateFlow()

    private val _adminCardProviders = MutableStateFlow<List<CardProviderConfig>>(emptyList())
    val adminCardProviders: StateFlow<List<CardProviderConfig>> = _adminCardProviders.asStateFlow()

    private val _adminPlans = MutableStateFlow<List<SubscriptionPlan>>(emptyList())
    val adminPlans: StateFlow<List<SubscriptionPlan>> = _adminPlans.asStateFlow()

    private val _adminRegionalPricing = MutableStateFlow<List<RegionalPrice>>(emptyList())
    val adminRegionalPricing: StateFlow<List<RegionalPrice>> = _adminRegionalPricing.asStateFlow()

    private val _adminReferralConfigs = MutableStateFlow<List<ReferralConfigRule>>(emptyList())
    val adminReferralConfigs: StateFlow<List<ReferralConfigRule>> = _adminReferralConfigs.asStateFlow()

    private val _adminReferrals = MutableStateFlow<List<ReferralEntry>>(emptyList())
    val adminReferrals: StateFlow<List<ReferralEntry>> = _adminReferrals.asStateFlow()

    private val _adminReferralRewards = MutableStateFlow<List<ReferralRewardEntry>>(emptyList())
    val adminReferralRewards: StateFlow<List<ReferralRewardEntry>> = _adminReferralRewards.asStateFlow()

    private val _adminCodes = MutableStateFlow<List<RedemptionCodeEntry>>(emptyList())
    val adminCodes: StateFlow<List<RedemptionCodeEntry>> = _adminCodes.asStateFlow()

    private val _adminFeatures = MutableStateFlow<List<FeaturePermissionRule>>(emptyList())
    val adminFeatures: StateFlow<List<FeaturePermissionRule>> = _adminFeatures.asStateFlow()

    private val _adminCampaigns = MutableStateFlow<List<NotificationCampaign>>(emptyList())
    val adminCampaigns: StateFlow<List<NotificationCampaign>> = _adminCampaigns.asStateFlow()

    private val _adminAutomationConfigs = MutableStateFlow<List<AutomationCategoryConfig>>(emptyList())
    val adminAutomationConfigs: StateFlow<List<AutomationCategoryConfig>> = _adminAutomationConfigs.asStateFlow()

    private val _adminNotifHistory = MutableStateFlow<List<NotificationHistoryEntry>>(emptyList())
    val adminNotifHistory: StateFlow<List<NotificationHistoryEntry>> = _adminNotifHistory.asStateFlow()

    private val _adminRoles = MutableStateFlow<List<AdminRoleRecord>>(emptyList())
    val adminRoles: StateFlow<List<AdminRoleRecord>> = _adminRoles.asStateFlow()

    private val _adminAuditLogs = MutableStateFlow<List<AuditLogEntry>>(emptyList())
    val adminAuditLogs: StateFlow<List<AuditLogEntry>> = _adminAuditLogs.asStateFlow()

    private val _adminPlaylists = MutableStateFlow<List<ManagedPlaylist>>(emptyList())
    val adminPlaylists: StateFlow<List<ManagedPlaylist>> = _adminPlaylists.asStateFlow()

    private val _selectedAdminPlaylistDetail = MutableStateFlow<PlaylistAdminDetail?>(null)
    val selectedAdminPlaylistDetail: StateFlow<PlaylistAdminDetail?> = _selectedAdminPlaylistDetail.asStateFlow()

    private val _playlistUploadProgress = MutableStateFlow<String?>(null)
    val playlistUploadProgress: StateFlow<String?> = _playlistUploadProgress.asStateFlow()

    private val _resolverOverview = MutableStateFlow(com.example.live.data.models.ResolverDashboardOverview())
    val resolverOverview: StateFlow<com.example.live.data.models.ResolverDashboardOverview> = _resolverOverview.asStateFlow()

    private val _adminWebsiteIntegration = MutableStateFlow(repository.state.value.globalConfig.websiteIntegrationConfig)
    val adminWebsiteIntegration: StateFlow<WebsiteIntegrationConfig> = _adminWebsiteConfigSafe()

    private fun _adminWebsiteConfigSafe(): StateFlow<WebsiteIntegrationConfig> = _adminWebsiteIntegration.asStateFlow()

    private val _isWebsiteLogoUploading = MutableStateFlow(false)
    val isWebsiteLogoUploading: StateFlow<Boolean> = _isWebsiteLogoUploading.asStateFlow()

    private val _isResolverBusy = MutableStateFlow(false)
    val isResolverBusy: StateFlow<Boolean> = _isResolverBusy.asStateFlow()

    private var lastUserUid: String? = null

    init {
        launchSafely {
            BeyondFirebaseMessagingService.ensureNotificationChannels(application)
            repository.refreshBootstrap(isSignedIn = false)
        }
    }

    fun onAuthUserChanged(user: FirebaseUser?) {
        val uid = user?.uid
        val shouldRetryOwnerBootstrap = user != null &&
            com.example.beyond.business.BeyondBusinessOwnerRegistry.isOwnerEmail(user.email) &&
            !state.value.adminAccess.isAdmin
        if (uid == lastUserUid && uid != null && state.value.isLoadedFromServer &&
            state.value.lastError == null && !shouldRetryOwnerBootstrap
        ) {
            return
        }
        lastUserUid = uid
        if (user == null) {
            repository.clearSessionStateOnSignOut()
            launchSafely { repository.refreshBootstrap(isSignedIn = false) }
        } else {
            launchSafely {
                repository.refreshBootstrap(isSignedIn = true)
                BeyondFirebaseMessagingService.syncCurrentFcmToken(getApplication())
            }
        }
    }

    fun refreshNow(isSignedIn: Boolean) {
        launchSafely {
            repository.refreshBootstrap(isSignedIn)
        }
    }

    fun onLocationPermissionUpdated(isSignedIn: Boolean) {
        refreshNow(isSignedIn)
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun clearLatestBankilyResult() {
        _latestBankilySubmitResult.value = null
    }

    fun hasFeatureAccess(featureKey: String, defaultIfUnknown: Boolean = true): Boolean {
        return repository.hasFeatureAccess(featureKey, defaultIfUnknown)
    }

    fun isMediaPlayable(
        mediaId: String,
        imdbId: String? = null,
        title: String? = null,
        mediaType: String = "MOVIE"
    ): Boolean = repository.isMediaPlayable(mediaId, imdbId, title, mediaType)

    fun isLiveChannelPlayable(channelId: String, channelName: String = ""): Boolean =
        repository.isLiveChannelPlayable(channelId, channelName)

    fun isDownloadsAllowed(): Boolean = repository.isDownloadsAllowed()

    fun isFollowing(followType: String, entityId: String): Boolean {
        return state.value.follows.any {
            it.followType.equals(followType, ignoreCase = true) &&
                it.entityId.equals(entityId, ignoreCase = true)
        }
    }

    fun toggleFollow(followType: String, entityId: String, entityName: String) {
        launchSafely {
            val res = repository.toggleFollow(followType, entityId, entityName)
            if (res.getOrNull() == true) {
                com.example.beyond.notifications.BeyondNotificationSyncWorker.enqueueImmediate(getApplication())
            }
            _statusMessage.value = res.fold(
                onSuccess = { added -> if (added) "Following $entityName for alerts" else "Unfollowed $entityName" },
                onFailure = { it.message ?: "Sign in to follow for alerts" }
            )
        }
    }

    fun applyReferralCode(code: String) {
        launchSafely {
            _isBusy.value = true
            try {
                val res = repository.applyReferralCode(code)
                _statusMessage.value = res.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Unable to apply referral code" }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun redeemCode(code: String, onSuccess: () -> Unit = {}) {
        launchSafely {
            _isBusy.value = true
            try {
                val res = repository.redeemCode(code)
                res.fold(
                    onSuccess = { msg ->
                        _statusMessage.value = msg
                        onSuccess()
                    },
                    onFailure = { err ->
                        _statusMessage.value = err.message ?: "Unable to redeem code"
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun submitBankilyPayment(
        planKey: String,
        paymentMethod: String = "bankily",
        senderPhone: String,
        transactionReference: String,
        activationMode: String,
        screenshotUri: Uri?,
        clientReference: String,
        preferredWhatsapp: String? = null
    ) {
        launchSafely {
            _isBusy.value = true
            try {
                val res = repository.submitBankilyPayment(
                    planKey = planKey,
                    paymentMethod = paymentMethod,
                    senderPhone = senderPhone,
                    transactionReference = transactionReference,
                    activationMode = activationMode,
                    screenshotUri = screenshotUri,
                    clientReference = clientReference,
                    preferredWhatsapp = preferredWhatsapp
                )
                res.fold(
                    onSuccess = { submitResult ->
                        _latestBankilySubmitResult.value = submitResult
                        _statusMessage.value = if (submitResult.whatsappAutoSent) {
                            "Payment logged and sent for review."
                        } else {
                            "Payment logged — continuing to WhatsApp..."
                        }
                    },
                    onFailure = { err ->
                        _statusMessage.value = err.message ?: "Payment submission failed"
                    }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun initiateCardCheckout(planKey: String, onUrlReady: (String) -> Unit) {
        launchSafely {
            _isBusy.value = true
            try {
                val res = repository.initiateCardCheckout(planKey)
                res.fold(
                    onSuccess = { url ->
                        if (url.isNotBlank()) onUrlReady(url)
                        else _statusMessage.value = "Card checkout URL is not configured."
                    },
                    onFailure = { _statusMessage.value = it.message }
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateNotificationPreferences(prefs: NotificationPreferences) {
        launchSafely {
            val res = repository.updateNotificationPreferences(prefs)
            if (res.isSuccess) {
                com.example.beyond.notifications.BeyondNotificationSyncWorker.enqueueImmediate(getApplication())
            } else {
                _statusMessage.value = res.exceptionOrNull()?.message ?: "Unable to save preferences"
            }
        }
    }

    // =========================================================================
    // Owner & Delegated Staff Admin Panel Operations
    // =========================================================================

    fun loadAdminSection(sectionIndex: Int) {
        val access = state.value.adminAccess
        if (!access.isAdmin) return
        launchSafely {
            _isAdminBusy.value = true
            try {
                when (sectionIndex) {
                    0 -> repository.adminFetchOverview().onSuccess { _adminOverview.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    1, 2 -> repository.adminListUsers().onSuccess { _adminUsers.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    3 -> repository.adminListPlans().onSuccess { (p, r) ->
                        _adminPlans.value = p
                        _adminRegionalPricing.value = r
                    }.onFailure { _statusMessage.value = it.message }
                    4 -> repository.adminListPayments().onSuccess { (pays, cards, _) ->
                        _adminPayments.value = pays
                        _adminCardProviders.value = cards
                    }.onFailure { _statusMessage.value = it.message }
                    5 -> repository.adminListReferrals().onSuccess { (cfg, refs, rewards) ->
                        _adminReferralConfigs.value = cfg
                        _adminReferrals.value = refs
                        _adminReferralRewards.value = rewards
                    }.onFailure { _statusMessage.value = it.message }
                    6 -> repository.adminListCodes().onSuccess { _adminCodes.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    7 -> repository.adminListFeatures().onSuccess { _adminFeatures.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    8 -> repository.adminListNotifications().onSuccess { (camps, autos, hist) ->
                        _adminCampaigns.value = camps
                        _adminAutomationConfigs.value = autos
                        _adminNotifHistory.value = hist
                    }.onFailure { _statusMessage.value = it.message }
                    9, 10 -> repository.refreshBootstrap(isSignedIn = true)
                    11 -> repository.adminListRoles().onSuccess { _adminRoles.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    12 -> repository.adminListAuditLogs().onSuccess { _adminAuditLogs.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    15 -> repository.adminListPlaylists().onSuccess { _adminPlaylists.value = it }
                        .onFailure { _statusMessage.value = it.message }
                    17 -> repository.adminFetchWebsiteIntegrationConfig()
                        .onSuccess { _adminWebsiteIntegration.value = it }
                        .onFailure { _statusMessage.value = it.message }
                }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminSearchUsers(query: String) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminListUsers(query)
                    .onSuccess { _adminUsers.value = it }
                    .onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminOpenUserDetail(userId: String) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminGetUserDetail(userId)
                    .onSuccess { _selectedAdminUserDetail.value = it }
                    .onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminDismissUserDetail() {
        _selectedAdminUserDetail.value = null
    }

    fun adminSetUserSuspended(userId: String, suspend: Boolean, reason: String?) {
        launchSafely {
            repository.adminManageUserStatus(userId, suspend, reason).onSuccess {
                _statusMessage.value = if (suspend) "User suspended" else "User reactivated"
                adminOpenUserDetail(userId)
                adminSearchUsers("")
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminModifyUserSubscription(
        userId: String,
        operation: String,
        planKey: String,
        days: Int,
        reason: String,
        countsAsPaid: Boolean
    ) {
        launchSafely {
            repository.adminManageUserSubscription(userId, operation, planKey, days, reason, countsAsPaid).onSuccess {
                _statusMessage.value = "Subscription updated ($operation)"
                adminOpenUserDetail(userId)
                adminSearchUsers("")
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSetUserFeatureOverride(userId: String, featureKey: String, granted: Boolean?, reason: String) {
        launchSafely {
            repository.adminSetUserFeatureOverride(userId, featureKey, granted, reason).onSuccess {
                _statusMessage.value = "User permission updated"
                adminOpenUserDetail(userId)
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSavePlan(plan: SubscriptionPlan) {
        launchSafely {
            repository.adminUpsertPlan(plan).onSuccess {
                _statusMessage.value = "Plan saved"
                loadAdminSection(3)
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSaveRegionalPrice(countryCode: String, currency: String, planKey: String, amount: Double) {
        launchSafely {
            repository.adminUpsertRegionalPrice(countryCode, currency, planKey, amount).onSuccess {
                _statusMessage.value = "Regional price updated"
                loadAdminSection(3)
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminReviewBankilyPayment(paymentId: String, decision: String, note: String?) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminReviewBankilyPayment(paymentId, decision, note).onSuccess { code ->
                    _statusMessage.value = if (!code.isNullOrBlank()) {
                        "Approved! Generated code: $code"
                    } else {
                        "Payment updated ($decision)"
                    }
                    loadAdminSection(4)
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminSaveCardProvider(config: CardProviderConfig) {
        launchSafely {
            repository.adminUpsertCardProvider(config).onSuccess {
                _statusMessage.value = "Card provider updated"
                loadAdminSection(4)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSavePaymentSettings(
        bankilyEnabled: Boolean,
        cardPaymentsEnabled: Boolean,
        cardPaymentLink: String,
        whatsappNumber: String,
        paymentMethods: List<LocalBankMethodConfig>
    ) {
        launchSafely {
            repository.adminUpdatePaymentSettings(
                bankilyEnabled = bankilyEnabled,
                cardPaymentsEnabled = cardPaymentsEnabled,
                cardPaymentLink = cardPaymentLink,
                whatsappNumber = whatsappNumber,
                paymentMethods = paymentMethods
            ).onSuccess {
                _statusMessage.value = "Payment numbers & card link saved"
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSaveReferralConfig(rule: ReferralConfigRule) {
        launchSafely {
            repository.adminUpdateReferralConfig(rule).onSuccess {
                _statusMessage.value = "Referral rule updated"
                loadAdminSection(5)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminReverseReferral(referralId: String, flagFraud: Boolean, reason: String) {
        launchSafely {
            repository.adminReverseReferral(referralId, flagFraud, reason).onSuccess {
                _statusMessage.value = if (flagFraud) "Referral flagged as fraud" else "Referral reward reversed"
                loadAdminSection(5)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminGenerateCodes(planKey: String, count: Int, codeType: String, campaignName: String?, expiresInDays: Int) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminGenerateCodes(planKey, count, codeType, campaignName, expiresInDays).onSuccess { created ->
                    _statusMessage.value = "Generated ${created.size} redemption code(s)"
                    loadAdminSection(6)
                }.onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminRevokeCode(code: String) {
        launchSafely {
            repository.adminRevokeCode(code).onSuccess {
                _statusMessage.value = "Code $code revoked"
                loadAdminSection(6)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminUpdateFeature(rule: FeaturePermissionRule) {
        launchSafely {
            repository.adminUpdateFeature(rule).onSuccess {
                _statusMessage.value = "Feature permission saved"
                loadAdminSection(7)
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminUpdateNotifAutomation(cfg: AutomationCategoryConfig) {
        launchSafely {
            repository.adminUpdateNotificationAutomation(cfg).onSuccess {
                _statusMessage.value = "Automation rule updated"
                loadAdminSection(8)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminCreateAndSendCampaign(
        title: String,
        body: String,
        targetAudience: String,
        targetUserId: String?,
        deepLinkType: String,
        deepLinkId: String?,
        sendNow: Boolean,
        scheduledForIso: String?
    ) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminCreateAndSendCampaign(
                    title, body, targetAudience, targetUserId, deepLinkType, deepLinkId, sendNow, scheduledForIso
                ).onSuccess { msg ->
                    if (sendNow) {
                        com.example.beyond.notifications.BeyondRemoteNotificationDispatcher.dispatchAdminSelfBroadcast(
                            context = getApplication(),
                            title = title,
                            body = body,
                            deepLinkType = deepLinkType,
                            deepLinkId = deepLinkId
                        )
                    }
                    _statusMessage.value = msg
                    loadAdminSection(8)
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminCancelCampaign(campaignId: String) {
        launchSafely {
            repository.adminCancelCampaign(campaignId).onSuccess {
                _statusMessage.value = "Campaign cancelled"
                loadAdminSection(8)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSaveGlobalConfig(cfg: GlobalAppConfig) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminUpdateGlobalConfig(cfg).onSuccess {
                    _statusMessage.value = "Global config saved"
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message ?: "Failed to save global config" }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun loadWebsiteIntegrationForAdmin() {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminFetchWebsiteIntegrationConfig()
                    .onSuccess { _adminWebsiteIntegration.value = it }
                    .onFailure { _statusMessage.value = it.message ?: "Failed to load website settings" }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminSaveWebsiteIntegration(
        cfg: WebsiteIntegrationConfig,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminSaveWebsiteIntegration(cfg)
                    .onSuccess { saved ->
                        _adminWebsiteIntegration.value = saved
                        val msg = if (saved.enabled) {
                            "Website Integration saved & active"
                        } else {
                            "Website Integration settings saved"
                        }
                        _statusMessage.value = msg
                        repository.refreshBootstrap(isSignedIn = true)
                        onDone(true, msg)
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "Failed to save Website Integration"
                        _statusMessage.value = msg
                        onDone(false, msg)
                    }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminDeleteWebsiteIntegration(
        preserveNativeLive: Boolean = true,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminDeleteWebsiteIntegration(preserveNativeLive)
                    .onSuccess { cleared ->
                        _adminWebsiteIntegration.value = cleared
                        val msg = "Configured website deleted"
                        _statusMessage.value = msg
                        repository.refreshBootstrap(isSignedIn = true)
                        onDone(true, msg)
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "Failed to delete configured website"
                        _statusMessage.value = msg
                        onDone(false, msg)
                    }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminUploadWebsiteLogo(
        uri: Uri,
        onResult: (String?) -> Unit
    ) {
        launchSafely {
            _isWebsiteLogoUploading.value = true
            try {
                repository.adminUploadWebsiteLogo(uri)
                    .onSuccess { res ->
                        if (res.publicUrl.isNotBlank()) {
                            _statusMessage.value = "Website logo uploaded"
                            onResult(res.publicUrl)
                        } else {
                            _statusMessage.value = "Logo upload returned empty URL"
                            onResult(null)
                        }
                    }
                    .onFailure { err ->
                        _statusMessage.value = err.message ?: "Logo upload failed"
                        onResult(null)
                    }
            } finally {
                _isWebsiteLogoUploading.value = false
            }
        }
    }

    fun saveUserWebsiteFgCode(code: String) {
        repository.saveUserWebsiteFgCode(code)
    }

    fun clearUserWebsiteFgCode() {
        repository.clearUserWebsiteFgCode()
    }

    fun adminSaveChannelsAndPatch(
        patch: AdminPatchRelease,
        notifyUsers: Boolean
    ) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminUpdateChannelsAndPatch(patch, notifyUsers).onSuccess { saved ->
                    _statusMessage.value = if (notifyUsers) {
                        "Patch v${saved.patchVersion} published & users notified"
                    } else {
                        "Channels & patch v${saved.patchVersion} saved"
                    }
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message ?: "Failed to publish patch" }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun markPatchInstalled(version: Int) {
        repository.markPatchInstalled(version)
    }

    fun adminSaveFreeContentAndAddons(
        freeContentConfig: FreeContentConfig,
        addonsConfig: List<AdminAddonConfig>? = null
    ) {
        launchSafely {
            repository.adminUpdateFreeContentAndAddons(freeContentConfig, addonsConfig).onSuccess {
                _statusMessage.value = "Paywall exceptions & add-ons saved"
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminPublishAnnouncement(title: String, body: String, targetTier: String, ctaLabel: String?) {
        launchSafely {
            repository.adminCreateAnnouncement(title, body, targetTier, ctaLabel).onSuccess {
                _statusMessage.value = "Announcement published"
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSaveVersionPolicy(policy: AppVersionPolicy) {
        launchSafely {
            repository.adminUpdateVersionPolicy(policy).onSuccess {
                _statusMessage.value = "Version policy saved"
                repository.refreshBootstrap(isSignedIn = true)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminSaveStaffRole(
        email: String,
        roleName: String,
        permissions: Map<String, Boolean>,
        isActive: Boolean,
        displayName: String = "",
        whatsappNumber: String = "",
        notes: String = ""
    ) {
        launchSafely {
            repository.adminUpsertStaffRole(
                email = email,
                roleName = roleName,
                permissions = permissions,
                isActive = isActive,
                displayName = displayName,
                whatsappNumber = whatsappNumber,
                notes = notes
            ).onSuccess {
                _statusMessage.value = "Staff role saved"
                loadAdminSection(11)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    fun adminRemoveStaffRole(email: String) {
        launchSafely {
            repository.adminRemoveStaffRole(email).onSuccess {
                _statusMessage.value = "Staff role removed"
                loadAdminSection(11)
            }.onFailure { _statusMessage.value = it.message }
        }
    }

    // =========================================================================
    // Centralized Playlist Manager Operations
    // =========================================================================

    fun adminLoadPlaylists() {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminListPlaylists()
                    .onSuccess { _adminPlaylists.value = it }
                    .onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminOpenPlaylistDetail(playlistId: String) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminGetPlaylistDetail(playlistId)
                    .onSuccess { _selectedAdminPlaylistDetail.value = it }
                    .onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminClearSelectedPlaylistDetail() {
        _selectedAdminPlaylistDetail.value = null
    }

    fun adminSaveCompletePlaylist(
        id: String?,
        name: String,
        description: String,
        existingLogoUrl: String,
        pendingLogoUri: Uri?,
        category: String,
        isActive: Boolean,
        isPublished: Boolean,
        existingSourceFileUrl: String,
        pendingM3uFileName: String?,
        pendingM3uRawContent: String?,
        relayBaseUrl: String,
        channels: List<ManagedPlaylistChannel>?,
        onSaved: (ManagedPlaylist) -> Unit = {}
    ) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                var finalLogoUrl = existingLogoUrl.trim()
                if (pendingLogoUri != null) {
                    _playlistUploadProgress.value = "Uploading playlist cover logo..."
                    val upLogo = repository.adminUploadPlaylistLogo(pendingLogoUri)
                    if (upLogo.isFailure) {
                        _statusMessage.value = upLogo.exceptionOrNull()?.message ?: "Logo upload failed"
                        return@launchSafely
                    }
                    finalLogoUrl = upLogo.getOrNull()?.publicUrl.orEmpty().ifBlank { finalLogoUrl }
                }

                var finalSourcePath = existingSourceFileUrl.trim()
                if (!pendingM3uRawContent.isNullOrBlank()) {
                    _playlistUploadProgress.value = "Storing M3U source file..."
                    val upM3u = repository.adminUploadPlaylistM3uFile(
                        rawContent = pendingM3uRawContent,
                        fileName = pendingM3uFileName ?: "playlist.m3u"
                    )
                    if (upM3u.isFailure) {
                        _statusMessage.value = upM3u.exceptionOrNull()?.message ?: "Playlist file upload failed"
                        return@launchSafely
                    }
                    finalSourcePath = upM3u.getOrNull()?.storagePath.orEmpty().ifBlank { finalSourcePath }
                }

                _playlistUploadProgress.value = if (isPublished) {
                    "Publishing playlist & ${channels?.count { it.isActive } ?: 0} channels..."
                } else {
                    "Saving playlist draft..."
                }

                repository.adminSavePlaylist(
                    id = id,
                    name = name,
                    description = description,
                    logoUrl = finalLogoUrl,
                    category = category,
                    isActive = isActive,
                    isPublished = isPublished,
                    sourceFileUrl = finalSourcePath,
                    relayBaseUrl = relayBaseUrl,
                    channels = channels
                ).onSuccess { saved ->
                    _statusMessage.value = if (saved.isPublished) {
                        "Published \"${saved.name}\" (${saved.channelCount} channels)"
                    } else {
                        "Saved draft \"${saved.name}\""
                    }
                    repository.adminListPlaylists().onSuccess { _adminPlaylists.value = it }
                    repository.refreshBootstrap(isSignedIn = true)
                    onSaved(saved)
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Failed to save playlist"
                }
            } finally {
                _playlistUploadProgress.value = null
                _isAdminBusy.value = false
            }
        }
    }

    fun adminTogglePlaylistState(
        playlistId: String,
        isActive: Boolean? = null,
        isPublished: Boolean? = null
    ) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminTogglePlaylistState(playlistId, isActive, isPublished)
                    .onSuccess { updated ->
                        _adminPlaylists.value = _adminPlaylists.value.map {
                            if (it.id == updated.id) updated else it
                        }
                        _statusMessage.value = "Updated \"${updated.name}\""
                        repository.refreshBootstrap(isSignedIn = true)
                    }
                    .onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminDeletePlaylist(playlistId: String, playlistName: String) {
        launchSafely {
            _isAdminBusy.value = true
            try {
                repository.adminDeletePlaylist(playlistId)
                    .onSuccess {
                        _adminPlaylists.value = _adminPlaylists.value.filterNot { it.id == playlistId }
                        if (_selectedAdminPlaylistDetail.value?.playlist?.id == playlistId) {
                            _selectedAdminPlaylistDetail.value = null
                        }
                        _statusMessage.value = "Deleted \"$playlistName\""
                        repository.refreshBootstrap(isSignedIn = true)
                    }
                    .onFailure { _statusMessage.value = it.message }
            } finally {
                _isAdminBusy.value = false
            }
        }
    }

    fun adminUploadChannelLogo(uri: Uri, onResult: (Result<String>) -> Unit) {
        launchSafely {
            _isAdminBusy.value = true
            _playlistUploadProgress.value = "Uploading channel logo..."
            try {
                val res = repository.adminUploadPlaylistLogo(
                    uri = uri,
                    fileName = "channel_logo.jpg",
                    assetType = "channel_logo"
                ).map { uploaded ->
                    uploaded.publicUrl.ifBlank {
                        throw IllegalStateException("Channel logo URL was empty after upload")
                    }
                }
                res.onSuccess {
                    _statusMessage.value = "Channel logo uploaded"
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Channel logo upload failed"
                }
                onResult(res)
            } finally {
                _playlistUploadProgress.value = null
                _isAdminBusy.value = false
            }
        }
    }

    // =========================================================================
    // Beyond Sync / Dynamic Stream Resolver Admin Operations
    // =========================================================================

    fun loadResolverOverview() {
        launchSafely {
            _isResolverBusy.value = true
            try {
                repository.businessClient.invokeAdminApi("resolver_get_overview")
                    .onSuccess { json ->
                        _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(
                            json.optJSONObject("overview")
                        )
                    }
                    .onFailure { _statusMessage.value = it.message ?: "Failed to load resolver status" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun testResolverServer(serverId: String) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                repository.businessClient.invokeAdminApi(
                    "resolver_test_server",
                    org.json.JSONObject().put("serverId", serverId)
                ).onSuccess { json ->
                    val r = json.optJSONObject("result")
                    val ok = r?.optBoolean("ok", false) == true
                    _statusMessage.value = if (ok) {
                        "Server OK · ${r?.optString("streamFormat")} (${r?.optInt("latencyMs")}ms)"
                    } else {
                        r?.optString("failureReason").orEmpty().ifBlank { "Server probe failed" }
                    }
                }.onFailure { _statusMessage.value = it.message ?: "Server test failed" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun refreshResolverServer(serverId: String) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                repository.businessClient.invokeAdminApi(
                    "resolver_refresh_server",
                    org.json.JSONObject().put("serverId", serverId)
                ).onSuccess { json ->
                    json.optJSONObject("overview")?.let {
                        _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                    }
                    val ok = json.optBoolean("ok", false)
                    val outcome = json.optJSONObject("outcome")
                    _statusMessage.value = if (ok) {
                        val fmt = outcome?.optJSONObject("resolvedPlayback")?.optString("stream_format", "HLS")
                        "Server refreshed ($fmt) & synced to all users"
                    } else {
                        outcome?.optString("error").orEmpty().ifBlank { "Server refresh failed" }
                    }
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message ?: "Server refresh failed" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun refreshAllResolverServers() {
        launchSafely {
            _isResolverBusy.value = true
            try {
                repository.businessClient.invokeAdminApi("resolver_refresh_all")
                    .onSuccess { json ->
                        json.optJSONObject("overview")?.let {
                            _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                        }
                        val total = json.optInt("total", 0)
                        val succeeded = json.optInt("succeeded", 0)
                        val failed = json.optInt("failed", 0)
                        _statusMessage.value = "Checked $total servers: $succeeded working, $failed unreachable"
                        repository.refreshBootstrap(isSignedIn = true)
                    }
                    .onFailure { _statusMessage.value = it.message ?: "Bulk refresh failed" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun updateResolverServerConfig(
        serverId: String,
        priorityOrder: Int? = null,
        isEnabled: Boolean? = null,
        autoFallbackEnabled: Boolean? = null
    ) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                val payload = org.json.JSONObject().put("serverId", serverId).apply {
                    if (priorityOrder != null) put("priorityOrder", priorityOrder)
                    if (isEnabled != null) put("isEnabled", isEnabled)
                    if (autoFallbackEnabled != null) put("autoFallbackEnabled", autoFallbackEnabled)
                }
                repository.businessClient.invokeAdminApi("resolver_update_server_config", payload)
                    .onSuccess { json ->
                        json.optJSONObject("overview")?.let {
                            _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                        }
                        repository.refreshBootstrap(isSignedIn = true)
                    }
                    .onFailure { _statusMessage.value = it.message ?: "Failed to update server config" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun saveResolverChannelWithPages(
        channelId: String? = null,
        name: String,
        logoUrl: String = "",
        categoryName: String = "Live",
        servers: List<com.example.live.data.models.ResolverServerPageInput>,
        playlistId: String? = null,
        playlistName: String? = null,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                val cleanName = name.trim()
                val validServers = servers.filter { it.pageUrl.trim().isNotBlank() }
                if (cleanName.isBlank() || validServers.isEmpty()) {
                    onDone(false, "Channel name and at least 1 website URL are required")
                    return@launchSafely
                }
                val payload = org.json.JSONObject().apply {
                    if (!channelId.isNullOrBlank()) put("channelId", channelId)
                    put("name", cleanName)
                    put("logoUrl", logoUrl.trim())
                    put("categoryName", categoryName.trim().ifBlank { "Live" })
                    put("isPublished", true)
                    put("inspectNow", true)
                    if (!playlistId.isNullOrBlank()) put("playlistId", playlistId.trim())
                    if (!playlistName.isNullOrBlank()) put("playlistName", playlistName.trim())
                    put(
                        "servers",
                        org.json.JSONArray().apply {
                            validServers.forEachIndexed { idx, srv ->
                                put(
                                    org.json.JSONObject().apply {
                                        if (!srv.id.isNullOrBlank()) put("id", srv.id)
                                        put("label", srv.label.trim().ifBlank { "Server ${idx + 1}" })
                                        put("pageUrl", srv.pageUrl.trim())
                                        put("referer", srv.referer.trim())
                                        put("userAgent", srv.userAgent.trim())
                                        put("priorityOrder", idx)
                                        put("isEnabled", srv.isEnabled)
                                        put("autoFallbackEnabled", srv.autoFallbackEnabled)
                                        put("sourceKind", "WEBPAGE")
                                    }
                                )
                            }
                        }
                    )
                }

                repository.businessClient.invokeAdminApi("resolver_save_channel_pages", payload)
                    .onSuccess { json ->
                        json.optJSONObject("overview")?.let {
                            _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                        }
                        val resultsArr = json.optJSONArray("serverResults")
                        var workingCount = 0
                        val totalChecked = resultsArr?.length() ?: 0
                        if (resultsArr != null) {
                            for (i in 0 until resultsArr.length()) {
                                if (resultsArr.optJSONObject(i)?.optBoolean("ok", false) == true) workingCount++
                            }
                        }
                        val msg = if (totalChecked > 0) {
                            "Saved \"$cleanName\" · $workingCount/$totalChecked servers extracted stream URLs"
                        } else {
                            "Saved \"$cleanName\" with ${validServers.size} server page(s)"
                        }
                        _statusMessage.value = msg
                        repository.adminListPlaylists().onSuccess { _adminPlaylists.value = it }
                        repository.refreshBootstrap(isSignedIn = true)
                        onDone(true, msg)
                    }
                    .onFailure { err ->
                        val errMsg = err.message ?: "Failed to inspect & save channel"
                        _statusMessage.value = errMsg
                        onDone(false, errMsg)
                    }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun addResolverServerPage(
        channelId: String,
        label: String,
        pageUrl: String,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                val payload = org.json.JSONObject().apply {
                    put("channelId", channelId)
                    put("label", label.trim())
                    put("pageUrl", pageUrl.trim())
                }
                repository.businessClient.invokeAdminApi("resolver_add_server_page", payload)
                    .onSuccess { json ->
                        json.optJSONObject("overview")?.let {
                            _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                        }
                        val outcome = json.optJSONObject("outcome")
                        val ok = outcome?.optBoolean("ok", false) == true
                        val msg = if (ok) {
                            "Server added & stream URL extracted"
                        } else {
                            "Server saved (${outcome?.optString("error")?.ifBlank { "Inspection pending" }})"
                        }
                        _statusMessage.value = msg
                        repository.refreshBootstrap(isSignedIn = true)
                        onDone(true, msg)
                    }
                    .onFailure { err ->
                        val errMsg = err.message ?: "Failed to add server page"
                        _statusMessage.value = errMsg
                        onDone(false, errMsg)
                    }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun deleteResolverServer(serverId: String) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                repository.businessClient.invokeAdminApi(
                    "resolver_delete_server",
                    org.json.JSONObject().put("serverId", serverId)
                ).onSuccess { json ->
                    json.optJSONObject("overview")?.let {
                        _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                    }
                    _statusMessage.value = "Server removed"
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message ?: "Failed to remove server" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun deleteResolverChannel(channelId: String, channelName: String) {
        launchSafely {
            _isResolverBusy.value = true
            try {
                repository.businessClient.invokeAdminApi(
                    "resolver_delete_channel",
                    org.json.JSONObject().put("channelId", channelId)
                ).onSuccess { json ->
                    json.optJSONObject("overview")?.let {
                        _resolverOverview.value = com.example.live.data.api.DynamicStreamResolverRepository.parseOverview(it)
                    }
                    _statusMessage.value = "Removed \"$channelName\" from Beyond Sync"
                    repository.refreshBootstrap(isSignedIn = true)
                }.onFailure { _statusMessage.value = it.message ?: "Failed to delete channel" }
            } finally {
                _isResolverBusy.value = false
            }
        }
    }

    fun recordBulkPlaylistImportSummary(
        playlistId: String?,
        fileName: String,
        totalEntries: Int,
        importedChannels: Int,
        groupedChannels: Int,
        serverVariantsCount: Int,
        duplicateCount: Int,
        rejectedCount: Int
    ) {
        launchSafely {
            val payload = org.json.JSONObject().apply {
                if (!playlistId.isNullOrBlank()) put("playlistId", playlistId)
                put("fileName", fileName)
                put("totalEntries", totalEntries)
                put("importedChannels", importedChannels)
                put("groupedChannels", groupedChannels)
                put("serverVariantsCount", serverVariantsCount)
                put("duplicateCount", duplicateCount)
                put("rejectedCount", rejectedCount)
            }
            repository.businessClient.invokeAdminApi("resolver_record_playlist_import", payload)
        }
    }

    fun syncGroupedChannelsToDynamicCms(
        groups: List<com.example.live.data.models.PlaylistImportReviewGroup>,
        onDone: (Int, Int) -> Unit = { _, _ -> }
    ) {
        launchSafely {
            val activeGroups = groups.filter { g -> g.mergeEnabled && g.variants.any { it.selectedForMerge } }
            if (activeGroups.isEmpty()) {
                onDone(0, 0)
                return@launchSafely
            }
            _isAdminBusy.value = true
            try {
                var syncedChannels = 0
                var syncedServers = 0
                for (grp in activeGroups) {
                    val selectedVariants = grp.variants.filter { it.selectedForMerge }.sortedBy { it.priorityOrder }
                    val primary = selectedVariants.firstOrNull()?.channel ?: continue
                    val saveChRes = repository.businessClient.invokeAiApi(
                        "cms_save_channel",
                        org.json.JSONObject().apply {
                            put("name", grp.suggestedChannelName.ifBlank { primary.channelName })
                            put("channelKey", grp.normalizedBaseName.replace("name:", "").replace("url:", ""))
                            put("logoUrl", grp.logoUrl.ifBlank { primary.logoUrl })
                            put("language", "Arabic")
                            put("isPublished", true)
                            put("streamUrl", primary.streamUrl)
                            put("streamType", primary.streamFormat.ifBlank { "HLS" })
                        }
                    ).getOrNull()
                    val cmsChannelId = saveChRes?.optJSONObject("channel")?.optString("id")?.takeIf { it.isNotBlank() }
                    if (!cmsChannelId.isNullOrBlank()) {
                        syncedChannels++
                        // Add remaining servers (2, 3, ...) as ordered backup servers on the single channel
                        selectedVariants.drop(1).forEachIndexed { idx, variant ->
                            repository.businessClient.invokeAiApi(
                                "cms_save_source",
                                org.json.JSONObject().apply {
                                    put("channelId", cmsChannelId)
                                    put("label", variant.serverLabel)
                                    put("streamUrl", variant.channel.streamUrl)
                                    put("streamType", variant.channel.streamFormat.ifBlank { "HLS" })
                                    put("isEnabled", true)
                                    put("priorityOrder", idx + 1)
                                }
                            ).onSuccess { syncedServers++ }
                        }
                    }
                }
                if (syncedChannels > 0) {
                    repository.refreshBootstrap(isSignedIn = true)
                }
                onDone(syncedChannels, syncedServers + syncedChannels)
            } finally {
                _isAdminBusy.value = false
            }
        }
    }
}
