package com.example.data.repository

import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.model.StudioBrand
import com.example.data.model.StudioBrandKind
import com.example.data.model.StudioBrandsCatalog
import com.example.data.stremio.client.StremioApiClient
import com.example.data.stremio.model.StremioMetaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class StudioCatalogRepository(
    private val apiClient: StremioApiClient = StremioApiClient(),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val catalogCache = ConcurrentHashMap<String, List<MediaItem>>()
    private val brandImdbIndex = ConcurrentHashMap<String, MutableSet<String>>()
    private val brandTitleIndex = ConcurrentHashMap<String, MutableSet<String>>()
    private val fetchMutex = Mutex()
    @Volatile
    private var hasWarmedNetworks = false

    private val _detectedCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val detectedCounts: StateFlow<Map<String, Int>> = _detectedCounts.asStateFlow()

    init {
        val initialCounts = LinkedHashMap<String, Int>()
        StudioBrandsCatalog.allBrands.forEach { brand ->
            val seedItems = brand.curatedCatalog.map { it.toMediaItem(brand.name) }
            recordBrandIdentifiers(brand.id, seedItems)
            initialCounts[brand.id] = seedItems.size
        }
        _detectedCounts.value = initialCounts
    }

    fun getCachedCatalog(brandId: String): List<MediaItem> = catalogCache[brandId].orEmpty()

    fun detectBrandsForItem(item: MediaItem): Set<String> {
        val matches = LinkedHashSet<String>()
        val normalizedId = (item.imdbId ?: item.id).trim().lowercase(Locale.US)
        val normalizedTitle = normalizeTitleKey(item.title)

        for ((brandId, imdbSet) in brandImdbIndex) {
            if (normalizedId.isNotBlank() && imdbSet.contains(normalizedId)) {
                matches.add(brandId)
            }
        }

        for ((brandId, titleSet) in brandTitleIndex) {
            if (!matches.contains(brandId) && normalizedTitle.isNotBlank() && titleSet.contains(normalizedTitle)) {
                matches.add(brandId)
            }
        }

        val haystack = buildString {
            append(item.provider).append(' ')
            append(item.badgeLabel.orEmpty()).append(' ')
            append(item.category).append(' ')
            append(item.overview)
        }.lowercase(Locale.US)

        val titleLower = item.title.lowercase(Locale.US)

        for (brand in StudioBrandsCatalog.allBrands) {
            if (matches.contains(brand.id)) continue
            val providerOrBadgeExact = item.provider.equals(brand.name, ignoreCase = true) ||
                item.badgeLabel.equals(brand.name, ignoreCase = true)
            if (providerOrBadgeExact) {
                matches.add(brand.id)
                continue
            }
            val matchedInText = brand.matchTerms.any { term ->
                containsWordTerm(haystack, term) || (term.length >= 5 && containsWordTerm(titleLower, term))
            }
            if (matchedInText) {
                matches.add(brand.id)
            }
        }
        return matches
    }

    fun organizeLoadedItemsByBrand(localPool: List<MediaItem>): Map<String, List<MediaItem>> {
        val grouped = LinkedHashMap<String, MutableList<MediaItem>>()
        StudioBrandsCatalog.allBrands.forEach { grouped[it.id] = mutableListOf() }

        for (item in localPool) {
            val brandIds = detectBrandsForItem(item)
            for (brandId in brandIds) {
                val brand = StudioBrandsCatalog.findById(brandId)
                val tagged = if (brand != null && item.badgeLabel.isNullOrBlank()) {
                    item.copy(badgeLabel = brand.name)
                } else {
                    item
                }
                grouped[brandId]?.add(tagged)
            }
        }

        val counts = LinkedHashMap<String, Int>()
        val result = LinkedHashMap<String, List<MediaItem>>()
        StudioBrandsCatalog.allBrands.forEach { brand ->
            val cached = catalogCache[brand.id].orEmpty()
            val detected = grouped[brand.id].orEmpty()
            val curated = brand.curatedCatalog.map { it.toMediaItem(brand.name) }
            val merged = mergeBrandItems(
                primary = mergeBrandItems(cached, detected),
                detectedFromFeeds = curated
            )
            result[brand.id] = merged
            counts[brand.id] = merged.size
        }
        _detectedCounts.value = counts
        return result
    }

    suspend fun warmNetworkIndexesIfNeeded(localPool: List<MediaItem> = emptyList()) = withContext(Dispatchers.IO) {
        if (hasWarmedNetworks) {
            if (localPool.isNotEmpty()) organizeLoadedItemsByBrand(localPool)
            return@withContext
        }
        fetchMutex.withLock {
            if (hasWarmedNetworks) {
                if (localPool.isNotEmpty()) organizeLoadedItemsByBrand(localPool)
                return@withLock
            }
            hasWarmedNetworks = true
            coroutineScope {
                StudioBrandsCatalog.popularNetworks.map { brand ->
                    async {
                        runCatching {
                            val liveItems = fetchNetworkCatalogRaw(brand)
                            val curated = brand.curatedCatalog.map { it.toMediaItem(brand.name) }
                            val combined = mergeBrandItems(curated, liveItems)
                            if (combined.isNotEmpty()) {
                                catalogCache[brand.id] = combined
                                recordBrandIdentifiers(brand.id, combined)
                            }
                        }
                    }
                }.awaitAll()
            }
            if (localPool.isNotEmpty()) {
                organizeLoadedItemsByBrand(localPool)
            } else {
                refreshDetectedCounts()
            }
        }
    }

    suspend fun fetchBrandCatalog(
        brand: StudioBrand,
        localPool: List<MediaItem> = emptyList(),
        forceRefresh: Boolean = false
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val curated = brand.curatedCatalog.map { it.toMediaItem(brand.name) }
        val localDetected = localPool.filter { detectBrandsForItem(it).contains(brand.id) }
            .map { if (it.badgeLabel.isNullOrBlank()) it.copy(badgeLabel = brand.name) else it }

        val existing = catalogCache[brand.id].orEmpty()
        if (!forceRefresh && existing.size >= curated.size && existing.isNotEmpty()) {
            return@withContext mergeBrandItems(existing, localDetected)
        }

        val liveFetched = coroutineScope {
            val remoteJob = async {
                when (brand.kind) {
                    StudioBrandKind.NETWORK -> fetchNetworkCatalogRaw(brand)
                    StudioBrandKind.COMPANY -> fetchCompanyCatalogRaw(brand)
                }
            }
            val enrichSeedsJob = async {
                enrichMissingSeedMetadata(
                    seeds = curated,
                    localDetected = localDetected,
                    brandName = brand.name
                )
            }
            val remoteItems = remoteJob.await()
            val enrichedSeeds = enrichSeedsJob.await()
            mergeBrandItems(
                primary = enrichedSeeds,
                detectedFromFeeds = remoteItems
            )
        }

        val finalList = mergeBrandItems(
            primary = liveFetched,
            detectedFromFeeds = localDetected
        )
        if (finalList.isNotEmpty()) {
            catalogCache[brand.id] = finalList
            recordBrandIdentifiers(brand.id, finalList)
        }
        refreshDetectedCounts()
        finalList
    }

    private suspend fun enrichMissingSeedMetadata(
        seeds: List<MediaItem>,
        localDetected: List<MediaItem>,
        brandName: String
    ): List<MediaItem> = coroutineScope {
        val preMerged = mergeBrandItems(seeds, localDetected)
        val needMeta = preMerged.filter { it.rating.isBlank() || it.overview.isBlank() }.take(18)
        if (needMeta.isEmpty()) return@coroutineScope preMerged

        val semaphore = Semaphore(6)
        val enrichedMap = needMeta.map { base ->
            async {
                semaphore.withPermit {
                    canonicalKey(base) to enrichWithCinemeta(base, brandName)
                }
            }
        }.awaitAll().toMap()

        preMerged.map { item -> enrichedMap[canonicalKey(item)] ?: item }
    }

    private suspend fun fetchNetworkCatalogRaw(brand: StudioBrand): List<MediaItem> = coroutineScope {
        val catalogId = brand.streamingCatalogId ?: return@coroutineScope emptyList()
        val movieJob = async {
            withTimeoutOrNull(7_000L) {
                apiClient.fetchCatalog(
                    manifestUrl = StudioBrandsCatalog.STREAMING_CATALOGS_MANIFEST_URL,
                    type = "movie",
                    catalogId = catalogId
                ).getOrNull()
            }.orEmpty()
        }
        val seriesJob = async {
            withTimeoutOrNull(7_000L) {
                apiClient.fetchCatalog(
                    manifestUrl = StudioBrandsCatalog.STREAMING_CATALOGS_MANIFEST_URL,
                    type = "series",
                    catalogId = catalogId
                ).getOrNull()
            }.orEmpty()
        }

        val movies = movieJob.await().map { it.toMediaItem(brand.name, MediaType.MOVIE) }
        val series = seriesJob.await().map { it.toMediaItem(brand.name, MediaType.TV_SHOW) }
        interleaveMoviesAndSeries(movies, series)
    }

    private suspend fun fetchCompanyCatalogRaw(brand: StudioBrand): List<MediaItem> = coroutineScope {
        if (brand.wikidataQIds.isEmpty()) return@coroutineScope emptyList()
        val query = buildWikidataSparqlQuery(brand.wikidataQIds)
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://query.wikidata.org/sparql?format=json&query=$encoded"

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/sparql-results+json")
            .header("User-Agent", "BeyondAndroidApp/1.0 (https://beyond.app)")
            .build()

        val rawJson = withTimeoutOrNull(10_000L) {
            runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull()
        } ?: return@coroutineScope emptyList()

        val baseItems = parseWikidataSparqlResults(rawJson, brand)
        if (baseItems.isEmpty()) return@coroutineScope emptyList()

        val semaphore = Semaphore(6)
        val enrichTarget = baseItems.take(18)
        val enrichedTop = enrichTarget.map { base ->
            async {
                semaphore.withPermit {
                    enrichWithCinemeta(base, brand.name)
                }
            }
        }.awaitAll()

        val rest = baseItems.drop(18)
        (enrichedTop + rest).distinctBy { it.imdbId ?: it.id }
    }

    private suspend fun enrichWithCinemeta(base: MediaItem, brandName: String): MediaItem {
        val imdb = base.imdbId ?: base.id
        val typeStr = if (base.type == MediaType.TV_SHOW) "series" else "movie"
        val meta = withTimeoutOrNull(3_200L) {
            apiClient.fetchMeta(
                manifestUrl = StudioBrandsCatalog.CINEMETA_MANIFEST_URL,
                type = typeStr,
                id = imdb
            ).getOrNull()
        } ?: return base

        return base.copy(
            title = meta.name.ifBlank { base.title },
            posterUrl = meta.poster ?: base.posterUrl,
            landscapeUrl = meta.background ?: meta.poster ?: base.landscapeUrl,
            backgroundUrl = meta.background ?: base.backgroundUrl,
            year = meta.year?.takeIf { it.isNotBlank() } ?: meta.releaseInfo ?: base.year,
            rating = meta.imdbRating?.takeIf { it.isNotBlank() } ?: base.rating,
            overview = meta.description?.takeIf { it.isNotBlank() } ?: base.overview,
            category = meta.genres?.take(2)?.joinToString(" · ")?.ifBlank { base.category } ?: base.category,
            cast = meta.cast ?: base.cast,
            director = meta.director ?: base.director,
            badgeLabel = brandName,
            provider = brandName
        )
    }

    private fun recordBrandIdentifiers(brandId: String, items: List<MediaItem>) {
        val imdbSet = brandImdbIndex.getOrPut(brandId) { ConcurrentHashMap.newKeySet() }
        val titleSet = brandTitleIndex.getOrPut(brandId) { ConcurrentHashMap.newKeySet() }
        for (item in items) {
            val key = (item.imdbId ?: item.id).trim().lowercase(Locale.US)
            if (key.startsWith("tt")) {
                imdbSet.add(key)
            }
            val titleKey = normalizeTitleKey(item.title)
            if (titleKey.isNotBlank()) {
                titleSet.add(titleKey)
            }
        }
    }

    private fun refreshDetectedCounts() {
        val counts = LinkedHashMap<String, Int>(_detectedCounts.value)
        StudioBrandsCatalog.allBrands.forEach { brand ->
            val cachedSize = catalogCache[brand.id]?.size ?: 0
            val minSeedSize = brand.curatedCatalog.size
            counts[brand.id] = maxOf(counts[brand.id] ?: 0, cachedSize, minSeedSize)
        }
        _detectedCounts.value = counts
    }

    companion object {
        internal fun buildWikidataSparqlQuery(wikidataQIds: List<String>, limit: Int = 45): String {
            val valuesClause = wikidataQIds.joinToString(" ") { qid ->
                if (qid.startsWith("wd:")) qid else "wd:$qid"
            }
            return """
                SELECT ?imdb (SAMPLE(?label) AS ?title) (MAX(?y) AS ?year) (SAMPLE(?isSeries) AS ?seriesFlag) (MAX(?links) AS ?popularity) WHERE {
                  VALUES ?company { $valuesClause }
                  { ?item wdt:P272 ?company . } UNION { ?item wdt:P750 ?company . }
                  ?item wdt:P345 ?imdb ;
                        rdfs:label ?label .
                  FILTER(LANG(?label) = "en")
                  FILTER(STRSTARTS(?imdb, "tt"))
                  OPTIONAL { ?item wdt:P577 ?pubDate . BIND(YEAR(?pubDate) AS ?yPub) }
                  OPTIONAL { ?item wdt:P580 ?startDate . BIND(YEAR(?startDate) AS ?yStart) }
                  BIND(COALESCE(?yPub, ?yStart) AS ?y)
                  OPTIONAL { ?item wikibase:sitelinks ?links . }
                  BIND(EXISTS { ?item wdt:P31 ?t . FILTER(?t IN (wd:Q5398426, wd:Q1259759, wd:Q581714)) } AS ?isSeries)
                }
                GROUP BY ?imdb
                ORDER BY DESC(?popularity)
                LIMIT $limit
            """.trimIndent()
        }

        internal fun parseWikidataSparqlResults(rawJson: String, brand: StudioBrand): List<MediaItem> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
            val results = root.optJSONObject("results") ?: return emptyList()
            val bindings = results.optJSONArray("bindings") ?: return emptyList()

            val items = mutableListOf<MediaItem>()
            val seenIds = HashSet<String>()
            for (i in 0 until bindings.length()) {
                val row = bindings.optJSONObject(i) ?: continue
                val imdb = row.optJSONObject("imdb")?.optString("value")?.trim().orEmpty()
                val title = row.optJSONObject("title")?.optString("value")?.trim().orEmpty()
                if (!imdb.startsWith("tt") || title.isBlank()) continue
                if (!seenIds.add(imdb)) continue

                val year = row.optJSONObject("year")?.optString("value")?.trim().orEmpty()
                val seriesFlag = row.optJSONObject("seriesFlag")?.optString("value")?.trim().orEmpty()
                val isSeries = seriesFlag.equals("true", ignoreCase = true) || seriesFlag == "1"

                items.add(
                    MediaItem(
                        id = imdb,
                        imdbId = imdb,
                        title = title,
                        type = if (isSeries) MediaType.TV_SHOW else MediaType.MOVIE,
                        provider = brand.name,
                        posterUrl = "https://images.metahub.space/poster/medium/$imdb/img",
                        landscapeUrl = "https://images.metahub.space/background/medium/$imdb/img",
                        backgroundUrl = "https://images.metahub.space/background/medium/$imdb/img",
                        category = if (isSeries) "TV Series · ${brand.name}" else brand.name,
                        year = year,
                        badgeLabel = brand.name,
                        rating = ""
                    )
                )
            }
            return items
        }

        internal fun mergeBrandItems(
            primary: List<MediaItem>,
            detectedFromFeeds: List<MediaItem>
        ): List<MediaItem> {
            if (primary.isEmpty()) return detectedFromFeeds.distinctBy { canonicalKey(it) }
            if (detectedFromFeeds.isEmpty()) return primary.distinctBy { canonicalKey(it) }

            val seen = LinkedHashMap<String, MediaItem>()
            primary.forEach { item ->
                val key = canonicalKey(item)
                seen.putIfAbsent(key, item)
            }
            detectedFromFeeds.forEach { extra ->
                val key = canonicalKey(extra)
                val existing = seen[key]
                if (existing == null) {
                    seen[key] = extra
                } else {
                    seen[key] = existing.copy(
                        posterUrl = existing.posterUrl ?: extra.posterUrl,
                        landscapeUrl = existing.landscapeUrl ?: extra.landscapeUrl,
                        backgroundUrl = existing.backgroundUrl ?: extra.backgroundUrl,
                        overview = existing.overview.ifBlank { extra.overview },
                        rating = existing.rating.ifBlank { extra.rating },
                        year = existing.year.ifBlank { extra.year },
                        category = if (existing.category.isBlank() || existing.category == existing.provider) {
                            extra.category.ifBlank { existing.category }
                        } else {
                            existing.category
                        },
                        cast = existing.cast ?: extra.cast,
                        director = existing.director ?: extra.director
                    )
                }
            }
            return seen.values.toList()
        }

        private fun canonicalKey(item: MediaItem): String {
            val idKey = (item.imdbId ?: item.id).trim().lowercase(Locale.US)
            return if (idKey.startsWith("tt")) idKey else normalizeTitleKey(item.title)
        }

        private fun normalizeTitleKey(title: String): String {
            return title.trim().lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
        }

        private fun interleaveMoviesAndSeries(
            movies: List<MediaItem>,
            series: List<MediaItem>
        ): List<MediaItem> {
            if (movies.isEmpty()) return series
            if (series.isEmpty()) return movies
            val merged = ArrayList<MediaItem>(movies.size + series.size)
            val seen = HashSet<String>()
            var mIdx = 0
            var sIdx = 0
            while (mIdx < movies.size || sIdx < series.size) {
                if (mIdx < movies.size) {
                    val m = movies[mIdx++]
                    if (seen.add(canonicalKey(m))) merged.add(m)
                }
                if (mIdx < movies.size) {
                    val m2 = movies[mIdx++]
                    if (seen.add(canonicalKey(m2))) merged.add(m2)
                }
                if (sIdx < series.size) {
                    val s = series[sIdx++]
                    if (seen.add(canonicalKey(s))) merged.add(s)
                }
            }
            return merged
        }

        private fun containsWordTerm(haystack: String, term: String): Boolean {
            if (haystack.isBlank() || term.isBlank()) return false
            val escaped = Regex.escape(term.lowercase(Locale.US))
            val regex = Regex("(?<![a-z0-9])$escaped(?![a-z0-9])")
            return regex.containsMatchIn(haystack)
        }
    }
}

private fun StremioMetaItem.toMediaItem(brandName: String, defaultType: MediaType): MediaItem {
    val resolvedId = imdb_id?.takeIf { it.isNotBlank() } ?: id
    val fallbackPoster = if (resolvedId.startsWith("tt")) {
        "https://images.metahub.space/poster/medium/$resolvedId/img"
    } else null
    val fallbackBackdrop = if (resolvedId.startsWith("tt")) {
        "https://images.metahub.space/background/medium/$resolvedId/img"
    } else null
    val resolvedType = when {
        type.equals("series", ignoreCase = true) -> MediaType.TV_SHOW
        type.equals("anime", ignoreCase = true) -> MediaType.ANIME
        else -> defaultType
    }
    return MediaItem(
        id = id,
        imdbId = resolvedId,
        title = name,
        type = resolvedType,
        provider = brandName,
        posterUrl = poster ?: fallbackPoster,
        landscapeUrl = banner ?: poster ?: fallbackBackdrop,
        backgroundUrl = banner ?: fallbackBackdrop,
        year = year?.takeIf { it.isNotBlank() } ?: releaseInfo.orEmpty(),
        rating = imdbRating.orEmpty(),
        overview = description.orEmpty(),
        category = genres?.take(2)?.joinToString(" · ")?.ifBlank { brandName } ?: brandName,
        badgeLabel = brandName
    )
}
