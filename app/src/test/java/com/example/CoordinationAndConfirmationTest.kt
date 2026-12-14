package com.example

import com.example.data.local.CreatorEntity
import com.example.data.local.SocialPostEntity
import com.example.domain.model.MarketTick
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalStatus
import com.example.engine.CoordinationDetector
import com.example.engine.MarketConfirmationEngine
import com.example.engine.MomentumScannerEngine
import com.example.engine.RiskManagementEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinationAndConfirmationTest {

    private val detector = CoordinationDetector()
    private val confirmationEngine = MarketConfirmationEngine()
    private val scanner = MomentumScannerEngine(detector, confirmationEngine)
    private val riskEngine = RiskManagementEngine(confirmationEngine)

    private fun makePost(
        id: String,
        handle: String,
        symbol: String = "TOKENUSDT",
        text: String,
        createdAtMs: Long,
        accountAgeDays: Int = 200,
        sentiment: String = "BULLISH",
        isDuplicate: Boolean = false,
        sourceId: String = "TELEGRAM",
        isVerified: Boolean = false,
        engagement: Int = 10
    ): SocialPostEntity = SocialPostEntity(
        id = id,
        authorHandle = handle,
        authorDisplayName = handle,
        authorFollowers = if (accountAgeDays < 30) 90 else 8500,
        isVerifiedCreator = isVerified,
        authorAccountAgeDays = accountAgeDays,
        rawText = text,
        detectedLanguage = "mixed",
        extractedSymbol = symbol,
        sentiment = sentiment,
        sentimentConfidence = 0.85,
        extractedEntryPrice = null,
        extractedTargetPrice = null,
        extractedStopPrice = null,
        extractedTimeframe = "15m",
        isDuplicateOrSpam = isDuplicate,
        duplicateClusterId = null,
        sourceLabel = sourceId,
        sourceId = sourceId,
        engagementCount = engagement,
        createdAtMs = createdAtMs
    )

    private fun makeCreator(
        handle: String,
        correct: Int,
        wrong: Int,
        spamFlags: Int = 0
    ): CreatorEntity = CreatorEntity(
        handle = handle,
        displayName = handle,
        followers = 500,
        isVerified = false,
        totalCalls = correct + wrong,
        correctCalls = correct,
        wrongCalls = wrong,
        pendingCalls = 0,
        expiredCalls = 0,
        avgRealizedRr = if (correct > wrong) 1.5 else -0.8,
        avgConfidence = 0.7,
        primaryBias = "BULLISH",
        spamFlags = spamFlags,
        lastActiveMs = 1_700_000_000_000L
    )

    @Test
    fun coordinationDetector_detectsSyntheticCoordinatedCampaign_andRejectsLongSignal() {
        val now = 1_700_000_000_000L
        val shillPosts = listOf(
            makePost(
                id = "c1",
                handle = "@shill_new_1",
                text = "TOKENUSDT 100x gem لا تفوتها انفجار وشيك 🚀🔥💎 #100x #gem #moon",
                createdAtMs = now - 90_000L,
                accountAgeDays = 4
            ),
            makePost(
                id = "c2",
                handle = "@shill_new_2",
                text = "TOKENUSDT gem 100x لا تفوتها شراء فوري 🚀🔥💎 #100x #gem #pump",
                createdAtMs = now - 70_000L,
                accountAgeDays = 7
            ),
            makePost(
                id = "c3",
                handle = "@shill_new_3",
                text = "TOKENUSDT 100x gem لا تفوتها فرصة العمر 🚀🔥💰 #100x #gem #crypto",
                createdAtMs = now - 50_000L,
                accountAgeDays = 12
            ),
            makePost(
                id = "c4",
                handle = "@shill_new_4",
                text = "TOKENUSDT gem 100x لا تفوتها الصاروخ انطلق 🚀🔥💎 #100x #gem #altcoin",
                createdAtMs = now - 30_000L,
                accountAgeDays = 9,
                isDuplicate = true
            )
        )
        val creators = mapOf(
            "@shill_new_1" to makeCreator("@shill_new_1", correct = 1, wrong = 6, spamFlags = 2),
            "@shill_new_2" to makeCreator("@shill_new_2", correct = 0, wrong = 5, spamFlags = 2),
            "@shill_new_3" to makeCreator("@shill_new_3", correct = 1, wrong = 4, spamFlags = 1)
        )
        val lowLiquidityTick = MarketTick(
            symbol = "TOKENUSDT",
            displayPair = "TOKEN/USDT",
            lastPrice = 0.045,
            priceChangePercent24h = 2.1,
            quoteVolume24hUsdt = 22_000_000.0,
            atrPercent = 2.4,
            spreadPercent = 0.04,
            priceChange15mPct = 1.0,
            oiChange15mPct = 2.0
        )

        val report = detector.analyzeCoin(
            symbol = "TOKENUSDT",
            postsInWindow15m = shillPosts,
            postsPrev15mCount = 0,
            tick = lowLiquidityTick,
            creators = creators,
            suspicionThreshold = 60
        )

        assertTrue("Expected suspicion > 60, got ${report.suspicionScore}", report.suspicionScore > 60)
        assertTrue(report.isSuspicious)
        assertTrue(report.lowLiquiditySpike)
        assertTrue(report.reasons.size >= 3)

        // Compare scanner score penalty vs organic non-suspicious baseline
        val candidates = scanner.scan15MinuteWindow(
            posts = shillPosts,
            marketTicks = mapOf("TOKENUSDT" to lowLiquidityTick),
            creators = creators,
            nowMs = now
        )
        val candidate = candidates.first { it.symbol == "TOKENUSDT" }
        assertNotNull(candidate.coordinationReport)
        assertTrue(candidate.coordinationReport!!.isSuspicious)
        assertTrue(candidate.topReasons.any { it.contains("حملة مشبوهة") })

        // Risk engine MUST block automatic LONG signal on a coordinated campaign
        val signal = riskEngine.buildSignal(candidate, lowLiquidityTick, RiskSettings(), now)
        assertEquals("LONG", signal.side)
        assertEquals(SignalStatus.REJECTED_RISK.name, signal.status)
        assertNotNull(signal.rejectionReason)
        assertTrue(signal.rejectionReason!!.contains("حملة مشبوهة"))
    }

    @Test
    fun coordinationDetector_doesNotFlagOrganicNaturalDiscussion() {
        val now = 1_700_000_000_000L
        val organicPosts = listOf(
            makePost(
                id = "o1",
                handle = "@analyst_macro",
                symbol = "SOLUSDT",
                text = "SOL breaks 4h resistance with steady spot bids around 142 and healthy funding",
                createdAtMs = now - 13 * 60_000L,
                accountAgeDays = 620,
                sourceId = "CRYPTOPANIC",
                isVerified = true,
                engagement = 120
            ),
            makePost(
                id = "o2",
                handle = "@onchain_desk",
                symbol = "SOLUSDT",
                text = "Solana DEX volume climbed 18% today while perp basis remains balanced",
                createdAtMs = now - 8 * 60_000L,
                accountAgeDays = 410,
                sourceId = "REDDIT",
                isVerified = true,
                engagement = 85
            ),
            makePost(
                id = "o3",
                handle = "@trader_khalid",
                symbol = "SOLUSDT",
                text = "متابعة ارتداد سولانا من منطقة الطلب اليومية مع إدارة مخاطرة منضبطة",
                createdAtMs = now - 4 * 60_000L,
                accountAgeDays = 340,
                sourceId = "MANUAL",
                isVerified = false,
                engagement = 40
            ),
            makePost(
                id = "o4",
                handle = "@quant_flow",
                symbol = "SOLUSDT",
                text = "Open interest expansion on SOLUSDT aligns with spot CVD trend",
                createdAtMs = now - 1 * 60_000L,
                accountAgeDays = 500,
                sourceId = "TELEGRAM",
                isVerified = false,
                engagement = 30
            )
        )
        val creators = mapOf(
            "@analyst_macro" to makeCreator("@analyst_macro", correct = 9, wrong = 2),
            "@onchain_desk" to makeCreator("@onchain_desk", correct = 7, wrong = 3),
            "@trader_khalid" to makeCreator("@trader_khalid", correct = 8, wrong = 2),
            "@quant_flow" to makeCreator("@quant_flow", correct = 6, wrong = 2)
        )
        val liquidTick = MarketTick(
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            lastPrice = 143.0,
            priceChangePercent24h = 3.2,
            quoteVolume24hUsdt = 780_000_000.0,
            atrPercent = 2.0,
            spreadPercent = 0.02,
            priceChange15mPct = 1.1,
            oiChange15mPct = 3.0
        )

        val report = detector.analyzeCoin(
            symbol = "SOLUSDT",
            postsInWindow15m = organicPosts,
            postsPrev15mCount = 3,
            tick = liquidTick,
            creators = creators,
            suspicionThreshold = 60
        )

        assertFalse("Organic posts should not be flagged (score=${report.suspicionScore})", report.isSuspicious)
        assertTrue(report.suspicionScore <= 30)
    }

    @Test
    fun marketConfirmation_scoresAllFourFuturesRegimesAccurately() {
        val settings = RiskSettings()

        // 1. Rising OI + rising price => strong bullish confirmation
        val strongBullTick = MarketTick(
            symbol = "ETHUSDT",
            displayPair = "ETH/USDT",
            lastPrice = 3250.0,
            priceChangePercent24h = 2.5,
            quoteVolume24hUsdt = 900_000_000.0,
            fundingRate = 0.0001,
            priceChange15mPct = 1.4,
            oiChange15mPct = 4.2,
            longAccountRatioPct = 53.0,
            volumeVsAvgRatio = 1.6
        )
        val strongBull = confirmationEngine.evaluate(strongBullTick, settings, hasVerifiedNewsCatalyst = true)
        assertTrue("Expected >= 45, got ${strongBull.score}", strongBull.score >= 45)
        assertTrue(strongBull.reasons.any { it.contains("تأكيد صعودي قوي") })

        // 2. Rising price + falling OI => weak rally (closing positions)
        val weakRallyTick = strongBullTick.copy(
            priceChange15mPct = 1.5,
            oiChange15mPct = -3.6,
            volumeVsAvgRatio = 1.2
        )
        val weakRally = confirmationEngine.evaluate(weakRallyTick, settings, hasVerifiedNewsCatalyst = false)
        assertTrue(weakRally.isWeakRallyOrDrop)
        assertTrue("Expected negative score on weak rally, got ${weakRally.score}", weakRally.score < 0)
        assertTrue(weakRally.reasons.any { it.contains("إغلاق مراكز") })

        // 3. Very high funding + crowded Long => reversal warning
        val crowdedTick = strongBullTick.copy(
            priceChange15mPct = 0.1,
            oiChange15mPct = 0.5,
            fundingRate = 0.0009, // 0.09% > 0.05% threshold
            longAccountRatioPct = 76.0, // > 65% threshold
            volumeVsAvgRatio = 1.1
        )
        val crowded = confirmationEngine.evaluate(crowdedTick, settings, hasVerifiedNewsCatalyst = false)
        assertTrue(crowded.isCrowdedReversalWarning)
        assertTrue("Expected <= -35 reversal warning, got ${crowded.score}", crowded.score <= -35)
        assertTrue(crowded.reasons.any { it.contains("تحذير من انعكاس") })

        // 4. Unusual volume without verified news => skepticism penalty
        val unusualVolTick = strongBullTick.copy(
            priceChange15mPct = 0.6,
            oiChange15mPct = 2.0,
            volumeVsAvgRatio = 3.8 // > 2.5x threshold
        )
        val unverifiedVol = confirmationEngine.evaluate(unusualVolTick, settings, hasVerifiedNewsCatalyst = false)
        val verifiedVol = confirmationEngine.evaluate(unusualVolTick, settings, hasVerifiedNewsCatalyst = true)
        assertTrue(unverifiedVol.isUnusualVolumeNoNews)
        assertTrue(unverifiedVol.reasons.any { it.contains("موضع شك") })
        assertTrue(unverifiedVol.score < verifiedVol.score)
    }

    @Test
    fun riskEngine_blocksSignalWhenMarketConfirmationStronglyOpposesDirection_andHonorsEditableThresholds() {
        val now = 1_700_000_000_000L
        val bullishOrganicPosts = listOf(
            makePost("b1", "@user_a", "AVAXUSDT", "AVAX breakout setup looking bullish on 15m", now - 6 * 60_000L, 250, "BULLISH"),
            makePost("b2", "@user_b", "AVAXUSDT", "Strong spot interest on AVAX near support", now - 4 * 60_000L, 300, "BULLISH"),
            makePost("b3", "@user_c", "AVAXUSDT", "AVAX momentum shifting up today", now - 2 * 60_000L, 190, "BULLISH")
        )
        val creators = mapOf(
            "@user_a" to makeCreator("@user_a", 7, 2),
            "@user_b" to makeCreator("@user_b", 6, 2),
            "@user_c" to makeCreator("@user_c", 5, 2)
        )
        // Market confirmation strongly opposes LONG: rising OI on falling price (-50) + crowded high funding (-45) => -95
        val hostileLongTick = MarketTick(
            symbol = "AVAXUSDT",
            displayPair = "AVAX/USDT",
            lastPrice = 28.5,
            priceChangePercent24h = -1.8,
            quoteVolume24hUsdt = 240_000_000.0,
            fundingRate = 0.0008,
            atrPercent = 2.0,
            spreadPercent = 0.02,
            priceChange15mPct = -1.2,
            oiChange15mPct = 3.4,
            longAccountRatioPct = 74.0,
            volumeVsAvgRatio = 1.4
        )
        val settings = RiskSettings(strongConfirmationOppositionThreshold = 25)
        val candidates = scanner.scan15MinuteWindow(
            posts = bullishOrganicPosts,
            marketTicks = mapOf("AVAXUSDT" to hostileLongTick),
            creators = creators,
            nowMs = now,
            settings = settings
        )
        val avaxCandidate = candidates.first { it.symbol == "AVAXUSDT" }
        assertEquals(SentimentDirection.BULLISH, avaxCandidate.direction)
        assertTrue((avaxCandidate.futuresConfirmation?.score ?: 0) <= -25)

        val blockedLongSignal = riskEngine.buildSignal(avaxCandidate, hostileLongTick, settings, now)
        assertEquals("LONG", blockedLongSignal.side)
        assertEquals(SignalStatus.REJECTED_RISK.name, blockedLongSignal.status)
        assertTrue(blockedLongSignal.rejectionReason!!.contains("تأكيد السوق يعاكس LONG"))

        // Now test Bearish social posts opposed by strong bullish Futures confirmation (+50) => blocks SHORT
        val bearishOrganicPosts = listOf(
            makePost("s1", "@user_a", "AVAXUSDT", "AVAX looks weak, shorting resistance", now - 6 * 60_000L, 250, "BEARISH"),
            makePost("s2", "@user_b", "AVAXUSDT", "Expecting AVAX pullback below 28", now - 4 * 60_000L, 300, "BEARISH"),
            makePost("s3", "@user_c", "AVAXUSDT", "Bearish divergence on AVAX 15m", now - 2 * 60_000L, 190, "BEARISH")
        )
        val bullishFuturesTick = hostileLongTick.copy(
            priceChangePercent24h = 2.2,
            priceChange15mPct = 1.5,
            oiChange15mPct = 4.0,
            fundingRate = 0.0001,
            longAccountRatioPct = 52.0
        )
        val bearCandidates = scanner.scan15MinuteWindow(
            posts = bearishOrganicPosts,
            marketTicks = mapOf("AVAXUSDT" to bullishFuturesTick),
            creators = creators,
            nowMs = now,
            settings = settings
        )
        val bearCandidate = bearCandidates.first { it.symbol == "AVAXUSDT" }
        assertEquals(SentimentDirection.BEARISH, bearCandidate.direction)
        assertTrue((bearCandidate.futuresConfirmation?.score ?: 0) >= 25)

        val blockedShortSignal = riskEngine.buildSignal(bearCandidate, bullishFuturesTick, settings, now)
        assertEquals("SHORT", blockedShortSignal.side)
        assertEquals(SignalStatus.REJECTED_RISK.name, blockedShortSignal.status)
        assertTrue(blockedShortSignal.rejectionReason!!.contains("تأكيد السوق يعاكس SHORT"))
    }
}
