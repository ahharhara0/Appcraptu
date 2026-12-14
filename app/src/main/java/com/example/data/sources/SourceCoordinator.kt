package com.example.data.sources

import com.example.domain.model.SourceHealthState
import com.example.domain.model.SourceId
import com.example.domain.model.SourceRuntimeStatus
import com.example.domain.model.SourcesConfig
import com.example.security.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout

data class CoordinatorFetchResult(
    val deduplicatedPosts: List<RawPost>,
    val duplicatesRemovedCount: Int,
    val isUsingDemoData: Boolean,
    val statuses: Map<SourceId, SourceRuntimeStatus>
)

/**
 * Coordinates all enabled SocialSource implementations in parallel with:
 * - Per-source timeout
 * - Exponential backoff retry
 * - Per-source rate limit respect
 * - Fault isolation (one failing source never breaks the app)
 * - Cross-source deduplication (URL + 72% text Jaccard similarity)
 * - Automatic Demo fallback when no real source is active
 */
class SourceCoordinator(
    private val sources: List<SocialSource>,
    private val perSourceTimeoutMs: Long = 12_000L,
    private val maxRetries: Int = 2,
    private val initialBackoffMs: Long = 300L,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val sleeper: suspend (Long) -> Unit = { delay(it) }
) {
    private val _sourceStatuses = MutableStateFlow<Map<SourceId, SourceRuntimeStatus>>(emptyMap())
    val sourceStatuses: StateFlow<Map<SourceId, SourceRuntimeStatus>> = _sourceStatuses.asStateFlow()

    private val _isDemoMode = MutableStateFlow(true)
    val isDemoMode: StateFlow<Boolean> = _isDemoMode.asStateFlow()

    private val lastFetchTimeMs = mutableMapOf<SourceId, Long>()
    private val lastSuccessTimeMs = mutableMapOf<SourceId, Long>()
    private val cachedPostsBySource = mutableMapOf<SourceId, List<RawPost>>()

    suspend fun fetchAllEnabled(
        config: SourcesConfig,
        since: Long,
        bypassRateLimit: Boolean = false
    ): CoordinatorFetchResult = coroutineScope {
        val now = clockMs()
        val realExternalEnabled = config.hasAnyExternalRealSourceEnabled
        val activeNonDemoSources = sources.filter { src ->
            src.sourceId != SourceId.DEMO && config.isEnabled(src.sourceId)
        }

        val statusMap = HashMap<SourceId, SourceRuntimeStatus>()
        for (src in sources) {
            if (!config.isEnabled(src.sourceId)) {
                statusMap[src.sourceId] = SourceRuntimeStatus(
                    sourceId = src.sourceId,
                    state = SourceHealthState.DISABLED,
                    message = "معطّل",
                    lastUpdatedMs = now,
                    lastSuccessMs = lastSuccessTimeMs[src.sourceId] ?: 0L
                )
            }
        }

        val deferredReal = activeNonDemoSources.map { src ->
            async { fetchSingleSourceSafely(src, since, now, bypassRateLimit) }
        }
        val realResults = deferredReal.awaitAll()

        val collectedRealPosts = mutableListOf<RawPost>()
        for ((srcId, posts, status) in realResults) {
            statusMap[srcId] = status
            collectedRealPosts.addAll(posts)
        }

        // Fall back to DemoSource if no real external source is enabled and no real posts were collected
        val demoSource = sources.firstOrNull { it.sourceId == SourceId.DEMO }
        val shouldUseDemo = !realExternalEnabled && collectedRealPosts.isEmpty() && config.demoEnabled
        val finalRawList = if (shouldUseDemo && demoSource != null) {
            val (_, demoPosts, demoStatus) = fetchSingleSourceSafely(demoSource, since, now, bypassRateLimit = true)
            statusMap[SourceId.DEMO] = demoStatus
            _isDemoMode.value = true
            demoPosts
        } else {
            val noRealActive = !realExternalEnabled && collectedRealPosts.isEmpty()
            _isDemoMode.value = noRealActive
            if (demoSource != null && !shouldUseDemo) {
                statusMap[SourceId.DEMO] = SourceRuntimeStatus(
                    sourceId = SourceId.DEMO,
                    state = if (config.demoEnabled) SourceHealthState.DISABLED else SourceHealthState.DISABLED,
                    message = "متوقف تلقائياً لوجود مصادر حقيقية",
                    lastUpdatedMs = now
                )
            }
            collectedRealPosts
        }

        _sourceStatuses.value = statusMap

        val (deduped, removedCount) = deduplicateAcrossSources(finalRawList)
        CoordinatorFetchResult(
            deduplicatedPosts = deduped,
            duplicatesRemovedCount = removedCount,
            isUsingDemoData = _isDemoMode.value,
            statuses = statusMap
        )
    }

    private suspend fun fetchSingleSourceSafely(
        source: SocialSource,
        since: Long,
        nowMs: Long,
        bypassRateLimit: Boolean
    ): Triple<SourceId, List<RawPost>, SourceRuntimeStatus> {
        val lastAt = lastFetchTimeMs[source.sourceId] ?: 0L
        val elapsed = nowMs - lastAt
        val prevSuccess = lastSuccessTimeMs[source.sourceId] ?: 0L
        if (!bypassRateLimit && lastAt > 0L && elapsed < source.minIntervalMs) {
            val waitSec = ((source.minIntervalMs - elapsed) / 1000L).coerceAtLeast(1L)
            val cached = cachedPostsBySource[source.sourceId].orEmpty()
            return Triple(
                source.sourceId,
                cached,
                SourceRuntimeStatus(
                    sourceId = source.sourceId,
                    state = SourceHealthState.DELAYED,
                    message = "متأخر — احترام حد الطلبات (${waitSec}ث)",
                    lastUpdatedMs = lastAt,
                    fetchedCount = cached.size,
                    lastSuccessMs = prevSuccess
                )
            )
        }

        var attempt = 0
        var lastError: Throwable? = null
        while (attempt <= maxRetries) {
            try {
                val posts = withTimeout(perSourceTimeoutMs) {
                    source.fetchPosts(since)
                }
                val finishedAt = clockMs()
                lastFetchTimeMs[source.sourceId] = finishedAt
                lastSuccessTimeMs[source.sourceId] = finishedAt
                cachedPostsBySource[source.sourceId] = posts
                return Triple(
                    source.sourceId,
                    posts,
                    SourceRuntimeStatus(
                        sourceId = source.sourceId,
                        state = SourceHealthState.WORKING,
                        message = "يعمل (${posts.size} منشور)",
                        lastUpdatedMs = finishedAt,
                        fetchedCount = posts.size,
                        lastSuccessMs = finishedAt
                    )
                )
            } catch (e: TimeoutCancellationException) {
                lastError = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: RateLimitException) {
                // Respect API rate limit immediately without hammering retries
                val rateLimitedAt = clockMs()
                lastFetchTimeMs[source.sourceId] = rateLimitedAt
                val cached = cachedPostsBySource[source.sourceId].orEmpty()
                return Triple(
                    source.sourceId,
                    cached,
                    SourceRuntimeStatus(
                        sourceId = source.sourceId,
                        state = SourceHealthState.DELAYED,
                        message = SecretRedactor.safeErrorMessage(e, "متأخر بسبب حد الطلبات (429)"),
                        lastUpdatedMs = rateLimitedAt,
                        fetchedCount = cached.size,
                        lastSuccessMs = prevSuccess
                    )
                )
            } catch (e: Exception) {
                lastError = e
            }

            if (attempt < maxRetries) {
                val backoff = initialBackoffMs * (1L shl attempt)
                sleeper(backoff)
            }
            attempt++
        }

        val errMsg = when (lastError) {
            is TimeoutCancellationException -> "انتهت المهلة (${perSourceTimeoutMs / 1000}ث)"
            else -> SecretRedactor.safeErrorMessage(lastError, "فشل الاتصال بالمصدر")
        }
        return Triple(
            source.sourceId,
            cachedPostsBySource[source.sourceId].orEmpty(),
            SourceRuntimeStatus(
                sourceId = source.sourceId,
                state = SourceHealthState.ERROR,
                message = errMsg,
                lastUpdatedMs = clockMs(),
                fetchedCount = 0,
                lastSuccessMs = prevSuccess
            )
        )
    }

    /**
     * Removes duplicates across multiple sources:
     * 1) Higher-trust sources are prioritized so verified news wins over copied reposts.
     * 2) Identical canonical URLs or >= 72% Jaccard token similarity are counted once.
     */
    fun deduplicateAcrossSources(posts: List<RawPost>): Pair<List<RawPost>, Int> {
        if (posts.isEmpty()) return emptyList<RawPost>() to 0

        val prioritized = posts.sortedWith(
            compareByDescending<RawPost> { it.source.initialTrustWeight }
                .thenByDescending { it.engagementCount }
                .thenByDescending { it.createdAtMs }
        )

        val kept = mutableListOf<RawPost>()
        val seenUrls = HashSet<String>()
        val seenTokenSets = mutableListOf<Set<String>>()
        var removed = 0

        for (post in prioritized) {
            val normUrl = normalizeUrl(post.postUrl)
            if (normUrl != null && !seenUrls.add(normUrl)) {
                removed++
                continue
            }

            val tokens = tokenize(post.text)
            val isTextDuplicate = seenTokenSets.any { existing ->
                jaccard(tokens, existing) >= 0.72
            }
            if (isTextDuplicate) {
                removed++
                continue
            }

            seenTokenSets.add(tokens)
            kept.add(post)
        }

        return kept to removed
    }

    private fun normalizeUrl(url: String?): String? {
        val raw = url?.trim()?.lowercase() ?: return null
        if (raw.isBlank()) return null
        return raw.substringBefore("?").trimEnd('/')
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }
}
