package com.example

import com.example.data.sources.CoordinatorFetchResult
import com.example.data.sources.RateLimitException
import com.example.data.sources.RawPost
import com.example.data.sources.SocialSource
import com.example.data.sources.SourceCoordinator
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SourceHealthState
import com.example.domain.model.SourceId
import com.example.domain.model.SourcesConfig
import com.example.engine.LightweightAiEngine
import com.example.engine.MomentumScannerEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceCoordinatorTest {

    private class FakeSocialSource(
        override val sourceId: SourceId,
        override val minIntervalMs: Long = 60_000L,
        override val requiresApiKey: Boolean = false,
        private val onFetch: suspend (Long) -> List<RawPost>
    ) : SocialSource {
        override val displayNameAr: String = sourceId.labelAr
        override val initialTrustWeight: Double = sourceId.initialTrustWeight
        var fetchCalls: Int = 0
            private set

        override suspend fun fetchPosts(since: Long): List<RawPost> {
            fetchCalls++
            return onFetch(since)
        }

        override suspend fun testConnection(): Result<String> = Result.success("OK")
    }

    @Test
    fun failingAndTimeoutSources_doNotStopWorkingSources_andReportErrorStatus() = runBlocking {
        var now = 1_700_000_000_000L
        val cryptoPanic = FakeSocialSource(SourceId.CRYPTOPANIC) {
            throw IllegalStateException("HTTP 500 Upstream Error")
        }
        val reddit = FakeSocialSource(SourceId.REDDIT) {
            delay(250L)
            emptyList()
        }
        val telegram = FakeSocialSource(SourceId.TELEGRAM) {
            listOf(
                RawPost(
                    id = "tg_1",
                    source = SourceId.TELEGRAM,
                    authorName = "@signals",
                    authorId = "@signals",
                    text = "SOL breakout above 160 TP 172 SL 154",
                    createdAtMs = now
                )
            )
        }
        val demo = FakeSocialSource(SourceId.DEMO) {
            listOf(
                RawPost(
                    id = "demo_1",
                    source = SourceId.DEMO,
                    authorName = "@demo",
                    authorId = "@demo",
                    text = "Demo post",
                    createdAtMs = now
                )
            )
        }

        val coordinator = SourceCoordinator(
            sources = listOf(cryptoPanic, reddit, telegram, demo),
            perSourceTimeoutMs = 60L,
            maxRetries = 1,
            initialBackoffMs = 5L,
            clockMs = { now },
            sleeper = { /* instant in unit test */ }
        )

        val config = SourcesConfig(
            cryptoPanicEnabled = true,
            redditEnabled = true,
            telegramEnabled = true,
            manualEnabled = false,
            demoEnabled = true
        )

        val result: CoordinatorFetchResult = coordinator.fetchAllEnabled(config, since = now - 60_000L)

        assertFalse(result.isUsingDemoData)
        assertEquals(1, result.deduplicatedPosts.size)
        assertEquals("tg_1", result.deduplicatedPosts.first().id)

        assertEquals(SourceHealthState.WORKING, result.statuses[SourceId.TELEGRAM]?.state)
        assertEquals(SourceHealthState.ERROR, result.statuses[SourceId.CRYPTOPANIC]?.state)
        assertEquals(SourceHealthState.ERROR, result.statuses[SourceId.REDDIT]?.state)
        assertEquals(0, demo.fetchCalls)
    }

    @Test
    fun crossSourceDeduplication_removesSameUrlAnd72PercentSimilarText_keepingHigherTrust() = runBlocking {
        val now = 1_700_000_000_000L
        val cpPost = RawPost(
            id = "cp_news_1",
            source = SourceId.CRYPTOPANIC,
            authorName = "CoinDesk",
            authorId = "coindesk",
            isVerifiedAuthor = true,
            text = "SOL breaks above 160 resistance with strong institutional futures volume today",
            postUrl = "https://news.example.com/sol-breakout?utm_source=cryptopanic",
            createdAtMs = now
        )
        val tgSameUrl = RawPost(
            id = "tg_repost_1",
            source = SourceId.TELEGRAM,
            authorName = "@chan1",
            authorId = "@chan1",
            text = "Breaking SOL news update link shared here",
            postUrl = "https://news.example.com/sol-breakout/",
            createdAtMs = now
        )
        val redditNearDuplicateText = RawPost(
            id = "rd_repost_1",
            source = SourceId.REDDIT,
            authorName = "u/trader",
            authorId = "u/trader",
            text = "SOL breaks above 160 resistance with strong futures volume today!",
            postUrl = "https://reddit.com/r/CryptoCurrency/comments/abc",
            createdAtMs = now
        )
        val uniqueManual = RawPost(
            id = "man_1",
            source = SourceId.MANUAL,
            authorName = "@square_alpha",
            authorId = "@square_alpha",
            text = "ETH ETF net inflows jump sharply while open interest builds",
            postUrl = "https://binance.com/square/post/999",
            createdAtMs = now
        )

        val coordinator = SourceCoordinator(
            sources = listOf(
                FakeSocialSource(SourceId.CRYPTOPANIC) { listOf(cpPost) },
                FakeSocialSource(SourceId.TELEGRAM) { listOf(tgSameUrl) },
                FakeSocialSource(SourceId.REDDIT) { listOf(redditNearDuplicateText) },
                FakeSocialSource(SourceId.MANUAL) { listOf(uniqueManual) }
            ),
            clockMs = { now }
        )

        val config = SourcesConfig(
            cryptoPanicEnabled = true,
            telegramEnabled = true,
            redditEnabled = true,
            manualEnabled = true,
            demoEnabled = false
        )

        val result = coordinator.fetchAllEnabled(config, since = now - 60_000L)
        assertEquals(2, result.duplicatesRemovedCount)
        assertEquals(2, result.deduplicatedPosts.size)
        val keptIds = result.deduplicatedPosts.map { it.id }.toSet()
        assertTrue("cp_news_1" in keptIds)
        assertTrue("man_1" in keptIds)
    }

    @Test
    fun rateLimiting_respectsMinInterval_andHandles429WithoutRetryStorm() = runBlocking {
        var now = 1_700_000_000_000L
        val cryptoPanic = FakeSocialSource(SourceId.CRYPTOPANIC, minIntervalMs = 60_000L) {
            listOf(
                RawPost(
                    id = "cp_${it}",
                    source = SourceId.CRYPTOPANIC,
                    authorName = "News",
                    authorId = "news",
                    text = "BTC liquidity rising fast",
                    createdAtMs = now
                )
            )
        }
        val reddit429 = FakeSocialSource(SourceId.REDDIT, minIntervalMs = 60_000L) {
            throw RateLimitException("429 Too Many Requests")
        }

        val coordinator = SourceCoordinator(
            sources = listOf(cryptoPanic, reddit429),
            maxRetries = 2,
            clockMs = { now },
            sleeper = {}
        )
        val config = SourcesConfig(cryptoPanicEnabled = true, redditEnabled = true, manualEnabled = false, demoEnabled = false)

        // 1st call: fetches both, reddit hits 429 immediately without retrying 3 times
        val r1 = coordinator.fetchAllEnabled(config, since = now - 60_000L)
        assertEquals(1, cryptoPanic.fetchCalls)
        assertEquals(1, reddit429.fetchCalls)
        assertEquals(SourceHealthState.WORKING, r1.statuses[SourceId.CRYPTOPANIC]?.state)
        assertEquals(SourceHealthState.DELAYED, r1.statuses[SourceId.REDDIT]?.state)

        // 2nd call after 20s (< 60s minInterval): skips network calls, serves cached + DELAYED status
        now += 20_000L
        val r2 = coordinator.fetchAllEnabled(config, since = now - 60_000L)
        assertEquals(1, cryptoPanic.fetchCalls)
        assertEquals(1, reddit429.fetchCalls)
        assertEquals(SourceHealthState.DELAYED, r2.statuses[SourceId.CRYPTOPANIC]?.state)
        assertEquals(1, r2.deduplicatedPosts.size)

        // 3rd call after another 45s (total 65s >= 60s): fetches CryptoPanic again
        now += 45_000L
        val r3 = coordinator.fetchAllEnabled(config, since = now - 60_000L)
        assertEquals(2, cryptoPanic.fetchCalls)
        assertEquals(SourceHealthState.WORKING, r3.statuses[SourceId.CRYPTOPANIC]?.state)
    }

    @Test
    fun demoFallback_runsWhenNoRealSourcesActive_andCoinGeckoRemainsNeutralInterestOnly() = runBlocking {
        val now = 1_700_000_000_000L
        val demo = FakeSocialSource(SourceId.DEMO) {
            listOf(
                RawPost(
                    id = "d1",
                    source = SourceId.DEMO,
                    authorName = "@demo",
                    authorId = "@demo",
                    text = "SOL bullish breakout",
                    createdAtMs = now
                )
            )
        }
        val coordinator = SourceCoordinator(sources = listOf(demo), clockMs = { now })

        val demoResult = coordinator.fetchAllEnabled(
            SourcesConfig(demoEnabled = true, manualEnabled = false),
            since = now - 60_000L
        )
        assertTrue(demoResult.isUsingDemoData)
        assertEquals(1, demoResult.deduplicatedPosts.size)

        // Now verify CoinGecko trending post is always neutral interest signal in AI + Scanner engines
        val cgRaw = RawPost(
            id = "cg_SOL",
            source = SourceId.COINGECKO_TRENDING,
            authorName = "CoinGecko Trending",
            authorId = "coingecko_trending",
            isVerifiedAuthor = true,
            isTrendingOnly = true,
            text = "Trending search coin on CoinGecko: SOL (#1) — bullish pump alert",
            createdAtMs = now
        )
        val processed = LightweightAiEngine().processRawPosts(listOf(cgRaw))
        assertEquals(1, processed.size)
        assertEquals("NEUTRAL", processed.first().sentiment)
        assertTrue(processed.first().isTrendingOnly)

        val candidates = MomentumScannerEngine().scan15MinuteWindow(
            posts = processed,
            marketTicks = emptyMap(),
            creators = emptyMap(),
            nowMs = now + 1000L
        )
        assertEquals(1, candidates.size)
        val cand = candidates.first()
        assertEquals(SentimentDirection.NEUTRAL, cand.direction)
        assertEquals(0, cand.bullishCount)
        assertEquals(0, cand.bearishCount)
        assertEquals(0.0, cand.bullishMomentum, 0.0001)
        assertEquals(0.0, cand.bearishMomentum, 0.0001)
        assertEquals(1, cand.mentions15m)
    }
}
