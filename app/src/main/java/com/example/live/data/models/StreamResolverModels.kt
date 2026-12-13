package com.example.live.data.models

import com.example.beyond.business.ManagedPlaylistChannel
import java.util.UUID

data class ResolvedPlaybackConfig(
    val channelId: String,
    val serverId: String? = null,
    val streamUrl: String,
    val audioStreamUrl: String? = null,
    val streamFormat: String = "HLS",
    val playerType: String = "NATIVE",
    val headers: Map<String, String> = emptyMap(),
    val userAgent: String? = null,
    val referer: String? = null,
    val expiresAtMs: Long = 0L,
    val validatedAtMs: Long = System.currentTimeMillis(),
    val fromServer: Boolean = false,
    val coalesced: Boolean = false
)

data class ResolverStatsSummary(
    val totalChannels: Int = 0,
    val totalServers: Int = 0,
    val workingServers: Int = 0,
    val failedServers: Int = 0,
    val needingRefresh: Int = 0,
    val activeJobsCount: Int = 0,
    val lastSuccessfulRefreshAt: String? = null
)

data class ResolverServerItem(
    val id: String,
    val channelId: String,
    val label: String,
    val streamUrl: String,
    val resolvedUrl: String? = null,
    val streamType: String = "HLS",
    val sourceKind: String = "WEBPAGE",
    val referer: String = "",
    val userAgent: String = "",
    val extractedHeadersCount: Int = 0,
    val priorityOrder: Int = 0,
    val isEnabled: Boolean = true,
    val autoFallbackEnabled: Boolean = true,
    val healthStatus: String = "UNVERIFIED",
    val consecutiveFailures: Int = 0,
    val needsRefresh: Boolean = false,
    val lastSuccessAt: String? = null,
    val lastFailureAt: String? = null,
    val lastError: String? = null,
    val expiresAt: String? = null,
    val retryLimit: Int = 3
)

data class ResolverChannelItem(
    val id: String,
    val channelKey: String,
    val name: String,
    val logoUrl: String = "",
    val categoryName: String = "Live",
    val isPublished: Boolean = true,
    val isEnabled: Boolean = true,
    val healthStatus: String = "UNVERIFIED",
    val servers: List<ResolverServerItem> = emptyList()
)

data class ResolverRefreshJobItem(
    val id: String,
    val serverId: String,
    val channelId: String,
    val status: String,
    val triggerType: String,
    val waiterCount: Int = 1,
    val createdAt: String = ""
)

data class ResolverRefreshHistoryItem(
    val id: String,
    val serverId: String,
    val channelId: String,
    val triggerType: String,
    val adapterName: String,
    val outcome: String,
    val httpStatus: Int? = null,
    val latencyMs: Int? = null,
    val resolvedFormat: String? = null,
    val errorMessage: String? = null,
    val createdAt: String = ""
)

data class ResolverPlaylistOption(
    val id: String,
    val name: String,
    val category: String = "General",
    val channelCount: Int = 0,
    val isPublished: Boolean = true
)

data class ResolverCategoryOption(
    val id: String,
    val name: String,
    val slug: String = ""
)

data class ResolverServerPageInput(
    val id: String? = null,
    val label: String = "",
    val pageUrl: String = "",
    val referer: String = "",
    val userAgent: String = "",
    val isEnabled: Boolean = true,
    val autoFallbackEnabled: Boolean = true
)

data class ResolverDashboardOverview(
    val stats: ResolverStatsSummary = ResolverStatsSummary(),
    val channels: List<ResolverChannelItem> = emptyList(),
    val activeJobs: List<ResolverRefreshJobItem> = emptyList(),
    val recentHistory: List<ResolverRefreshHistoryItem> = emptyList(),
    val recentFailures: List<ResolverRefreshHistoryItem> = emptyList(),
    val playlists: List<ResolverPlaylistOption> = emptyList(),
    val categories: List<ResolverCategoryOption> = emptyList()
)

data class ResolverOperationResult(
    val ok: Boolean,
    val message: String,
    val streamFormat: String = "",
    val resolvedUrl: String = "",
    val httpStatus: Int? = null,
    val latencyMs: Int? = null
)

data class PlaylistServerVariantCandidate(
    val channel: ManagedPlaylistChannel,
    val serverLabel: String,
    val priorityOrder: Int,
    val selectedForMerge: Boolean = true
)

data class PlaylistImportReviewGroup(
    val groupId: String = UUID.randomUUID().toString(),
    val normalizedBaseName: String,
    val suggestedChannelName: String,
    val category: String,
    val logoUrl: String = "",
    val variants: List<PlaylistServerVariantCandidate>,
    val mergeEnabled: Boolean = true
)
