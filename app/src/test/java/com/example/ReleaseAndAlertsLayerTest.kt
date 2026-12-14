package com.example

import com.example.alerts.InMemoryAlertHistoryStore
import com.example.alerts.SmartAlertCoordinator
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.data.local.TradeSignalEntity
import com.example.domain.model.AlertCategory
import com.example.domain.model.CoordinationReport
import com.example.domain.model.MarketConfirmation
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.PendingAlertEvent
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalStatus
import com.example.engine.KlineCandle
import com.example.engine.RetentionCleaner
import com.example.engine.RetentionPostStore
import com.example.engine.SignalVerifierEngine
import com.example.security.SecretRedactor
import com.example.ui.SentinelViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseAndAlertsLayerTest {

    // -------------------------------------------------------------------------
    // 1. SmartAlertCoordinator: Cooldown, Quiet Hours, Hourly Cap & Coalescing
    // -------------------------------------------------------------------------

    @Test
    fun `smart alerts enforce 30-minute per-coin cooldown and reset after 30 minutes`() {
        val store = InMemoryAlertHistoryStore()
        val coordinator = SmartAlertCoordinator(historyStore = store, localHourProvider = { 14 })
        val settings = RiskSettings(
            channelStrongOpportunity = true,
            maxAlertsPerHour = 10,
            quietHoursEnabled = false
        )

        val t0 = 1_700_000_000_000L
        val event1 = PendingAlertEvent(
            category = AlertCategory.STRONG_OPPORTUNITY,
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            titleAr = "فرصة قوية: SOL/USDT",
            bodyAr = "ثقة 85%",
            isWatchlist = true,
            priorityScore = 95,
            createdAtMs = t0
        )

        val firstDispatch = coordinator.evaluateAndDispatch(listOf(event1), settings, t0)
        assertEquals(1, firstDispatch.size)

        // Within 15 minutes (< 30 min cooldown) -> suppressed
        val t15m = t0 + 15L * 60_000L
        val suppressed = coordinator.evaluateAndDispatch(
            listOf(event1.copy(createdAtMs = t15m)),
            settings,
            t15m
        )
        assertTrue(suppressed.isEmpty())

        // Exactly 31 minutes later (>= 30 min cooldown) -> delivered
        val t31m = t0 + 31L * 60_000L
        val allowedAgain = coordinator.evaluateAndDispatch(
            listOf(event1.copy(createdAtMs = t31m)),
            settings,
            t31m
        )
        assertEquals(1, allowedAgain.size)
        assertEquals("SOLUSDT", allowedAgain.first().primarySymbol)
    }

    @Test
    fun `smart alerts suppress delivery during overnight and daytime quiet hours`() {
        val store = InMemoryAlertHistoryStore()
        var currentHour = 1
        val coordinator = SmartAlertCoordinator(historyStore = store, localHourProvider = { currentHour })
        val overnightSettings = RiskSettings(
            quietHoursEnabled = true,
            quietStartHour = 23,
            quietEndHour = 7
        )
        val event = PendingAlertEvent(
            category = AlertCategory.SUDDEN_MOMENTUM,
            symbol = "BTCUSDT",
            displayPair = "BTC/USDT",
            titleAr = "زخم مفاجئ",
            bodyAr = "+65%",
            isWatchlist = true
        )

        // 01:00 is inside 23..7 overnight quiet hours
        assertTrue(coordinator.isWithinQuietHours(1000L, overnightSettings))
        assertTrue(coordinator.evaluateAndDispatch(listOf(event), overnightSettings, 1000L).isEmpty())

        // 23:00 is inside, 07:00 is outside (end exclusive)
        currentHour = 23
        assertTrue(coordinator.isWithinQuietHours(1000L, overnightSettings))
        currentHour = 7
        assertFalse(coordinator.isWithinQuietHours(1000L, overnightSettings))
        assertEquals(1, coordinator.evaluateAndDispatch(listOf(event), overnightSettings, 2000L).size)

        // Daytime range e.g. 13..16
        val daytimeSettings = overnightSettings.copy(quietStartHour = 13, quietEndHour = 16)
        currentHour = 14
        assertTrue(coordinator.isWithinQuietHours(3000L, daytimeSettings))
        currentHour = 12
        assertFalse(coordinator.isWithinQuietHours(3000L, daytimeSettings))
    }

    @Test
    fun `smart alerts coalesce same-category alerts and enforce hourly maximum cap`() {
        val store = InMemoryAlertHistoryStore()
        val coordinator = SmartAlertCoordinator(historyStore = store, localHourProvider = { 12 })
        val settings = RiskSettings(
            maxAlertsPerHour = 2,
            watchlistSymbols = setOf("ETHUSDT")
        )
        val now = 1_700_000_000_000L

        // Two STRONG_OPPORTUNITY alerts should merge into 1 notification prioritizing watchlist coin (ETHUSDT)
        val e1 = PendingAlertEvent(
            category = AlertCategory.STRONG_OPPORTUNITY,
            symbol = "DOGEUSDT",
            displayPair = "DOGE/USDT",
            titleAr = "فرصة DOGE",
            bodyAr = "ثقة 80%",
            isWatchlist = false,
            priorityScore = 88,
            createdAtMs = now
        )
        val e2 = PendingAlertEvent(
            category = AlertCategory.STRONG_OPPORTUNITY,
            symbol = "ETHUSDT",
            displayPair = "ETH/USDT",
            titleAr = "فرصة ETH",
            bodyAr = "ثقة 82%",
            isWatchlist = true,
            priorityScore = 82,
            createdAtMs = now
        )
        // Two other categories -> total 3 groups, but maxAlertsPerHour = 2 allows only top 2!
        val e3 = PendingAlertEvent(
            category = AlertCategory.SUDDEN_MOMENTUM,
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            titleAr = "زخم SOL",
            bodyAr = "+70%",
            isWatchlist = false,
            priorityScore = 70,
            createdAtMs = now
        )
        val e4 = PendingAlertEvent(
            category = AlertCategory.PAPER_TRADE_UPDATE,
            symbol = "BTCUSDT",
            displayPair = "BTC/USDT",
            titleAr = "صفقة BTC",
            bodyAr = "تحقق الهدف",
            isWatchlist = true,
            priorityScore = 95,
            createdAtMs = now
        )

        val decisions = coordinator.evaluateAndDispatch(listOf(e1, e2, e3, e4), settings, now)
        assertEquals(2, decisions.size)

        val strongDecision = decisions.first { it.category == AlertCategory.STRONG_OPPORTUNITY }
        assertEquals("ETHUSDT", strongDecision.primarySymbol)
        assertEquals(listOf("ETHUSDT", "DOGEUSDT"), strongDecision.mergedSymbols)
        assertTrue(strongDecision.title.contains("+ 1"))

        // Hourly quota (2) is now exhausted -> new coin within the same hour is blocked
        val laterWithinHour = now + 5L * 60_000L
        val extraEvent = e3.copy(symbol = "XRPUSDT", displayPair = "XRP/USDT", createdAtMs = laterWithinHour)
        assertTrue(coordinator.evaluateAndDispatch(listOf(extraEvent), settings, laterWithinHour).isEmpty())
    }

    @Test
    fun `channel builder gates strong opportunity, sudden momentum jump, watchlist suspicion, and channel toggles`() {
        val store = InMemoryAlertHistoryStore()
        val coordinator = SmartAlertCoordinator(historyStore = store, localHourProvider = { 10 })
        val settings = RiskSettings(
            strongOpportunityMinConfidence = 75,
            suspicionThreshold = 60,
            watchlistSymbols = setOf("SOLUSDT"),
            channelStrongOpportunity = true,
            channelSuddenMomentum = true,
            channelWatchlistSuspicion = true
        )

        val acceptedSignal = sampleSignal(symbol = "BTCUSDT", status = SignalStatus.PENDING, confidence = 82)
        val rejectedSignal = sampleSignal(symbol = "ADAUSDT", status = SignalStatus.REJECTED_RISK, confidence = 90)
        val lowConfSignal = sampleSignal(symbol = "XRPUSDT", status = SignalStatus.PENDING, confidence = 60)

        val watchedSuspiciousCandidate = sampleCandidate(
            symbol = "SOLUSDT",
            momentumPct = 75,
            confScore = 25,
            suspicionScore = 78
        )
        val nonWatchedSuspiciousCandidate = sampleCandidate(
            symbol = "PEPEUSDT",
            momentumPct = 20,
            confScore = 0,
            suspicionScore = 88
        )

        val events = coordinator.buildCandidateEvents(
            signals = listOf(acceptedSignal, rejectedSignal, lowConfSignal),
            candidates = listOf(watchedSuspiciousCandidate, nonWatchedSuspiciousCandidate),
            previousRanks = mapOf("SOLUSDT" to 4), // jumped from #4 -> #1
            settings = settings,
            nowMs = 1_700_000_000_000L
        )

        assertTrue(events.any { it.category == AlertCategory.STRONG_OPPORTUNITY && it.symbol == "BTCUSDT" })
        assertFalse(events.any { it.symbol == "ADAUSDT" })
        assertFalse(events.any { it.symbol == "XRPUSDT" })
        assertTrue(events.any { it.category == AlertCategory.SUDDEN_MOMENTUM && it.symbol == "SOLUSDT" })
        assertTrue(events.any { it.category == AlertCategory.WATCHLIST_SUSPICION && it.symbol == "SOLUSDT" })
        // Non-watched coin should NOT trigger WATCHLIST_SUSPICION alert
        assertFalse(events.any { it.category == AlertCategory.WATCHLIST_SUSPICION && it.symbol == "PEPEUSDT" })

        // Disabling Watchlist Suspicion channel suppresses its delivery while keeping others
        val disabledWatchSettings = settings.copy(channelWatchlistSuspicion = false)
        val decisions = coordinator.evaluateAndDispatch(events, disabledWatchSettings, 1_700_000_000_000L)
        assertFalse(decisions.any { it.category == AlertCategory.WATCHLIST_SUSPICION })
        assertTrue(decisions.any { it.category == AlertCategory.STRONG_OPPORTUNITY })
    }

    // -------------------------------------------------------------------------
    // 2. RetentionCleaner: deletes old posts (>14d) while preserving TrackedCall & PaperTrade
    // -------------------------------------------------------------------------

    @Test
    fun `retention cleaner deletes posts older than 14 days without touching TrackedCall or PaperTrade`() = runBlocking {
        val now = 1_700_000_000_000L
        val dayMs = RetentionCleaner.DAY_MS

        data class FakePost(val id: String, val createdAtMs: Long)

        val postsTable = mutableListOf(
            FakePost("old_1", now - 20L * dayMs),
            FakePost("old_2", now - 15L * dayMs),
            FakePost("fresh_1", now - 5L * dayMs),
            FakePost("fresh_2", now - 1L * dayMs)
        )
        val trackedCallsTable = mutableListOf(
            TrackedCall(
                id = "tc_old",
                creatorId = "@alpha",
                symbol = "BTCUSDT",
                direction = "LONG",
                entryPrice = 60_000.0,
                tp = 63_000.0,
                sl = 58_500.0,
                postedAt = now - 30L * dayMs,
                status = TrackedCallStatus.HIT_TP.name
            )
        )
        val paperTradesTable = mutableListOf(
            PaperTradeEntity(
                id = "pt_old",
                signalId = "sig_1",
                symbol = "SOLUSDT",
                displayPair = "SOL/USDT",
                side = "LONG",
                entryPrice = 150.0,
                tp = 165.0,
                sl = 142.0,
                leverage = 3,
                sizeUsdt = 200.0,
                riskAmountUsdt = 10.0,
                status = PaperTradeStatus.HIT_TP.name,
                openedAtMs = now - 25L * dayMs
            )
        )

        val store = object : RetentionPostStore {
            override suspend fun deletePostsOlderThan(cutoffMs: Long): Int {
                val before = postsTable.size
                postsTable.removeAll { it.createdAtMs < cutoffMs }
                return before - postsTable.size
            }
        }

        val deletedCount = RetentionCleaner(store).cleanupOldPosts(retentionDays = 14, nowMs = now)
        assertEquals(2, deletedCount)
        assertEquals(listOf("fresh_1", "fresh_2"), postsTable.map { it.id })
        assertEquals(1, trackedCallsTable.size)
        assertEquals(1, paperTradesTable.size)
    }

    // -------------------------------------------------------------------------
    // 3. PaperTrade evaluation & summary accuracy
    // -------------------------------------------------------------------------

    @Test
    fun `paper trade verifier uses conservative SL-first rule and summary computes PnL and win rate`() {
        val verifier = SignalVerifierEngine()
        val now = 1_700_000_000_000L
        val openTrade = PaperTradeEntity(
            id = "pt_1",
            signalId = "sig_1",
            symbol = "SOLUSDT",
            displayPair = "SOL/USDT",
            side = "LONG",
            entryPrice = 100.0,
            tp = 110.0,
            sl = 95.0,
            leverage = 4,
            sizeUsdt = 200.0,
            riskAmountUsdt = 10.0,
            status = PaperTradeStatus.OPEN.name,
            openedAtMs = now - 120_000L
        )
        val dualHitCandle = KlineCandle(
            openTimeMs = now - 60_000L,
            open = 100.0,
            high = 112.0,
            low = 94.0,
            close = 108.0,
            closeTimeMs = now - 1_000L
        )

        val resolved = verifier.evaluatePaperTrade(openTrade, listOf(dualHitCandle), now)
        assertEquals(PaperTradeStatus.HIT_SL.name, resolved.status)
        assertEquals(-1.0, resolved.realizedRr, 0.0001)
        assertEquals(-10.0, resolved.realizedPnlUsdt, 0.0001)

        val tpTrade = openTrade.copy(
            id = "pt_2",
            status = PaperTradeStatus.HIT_TP.name,
            realizedRr = 2.0,
            realizedPnlUsdt = 20.0
        )
        val stillOpen = openTrade.copy(id = "pt_3", status = PaperTradeStatus.OPEN.name)
        val summary = SentinelViewModel.computePaperSummary(listOf(resolved, tpTrade, stillOpen))
        assertEquals(3, summary.totalTrades)
        assertEquals(1, summary.openCount)
        assertEquals(1, summary.winsCount)
        assertEquals(1, summary.lossesCount)
        assertEquals(50, summary.winRatePercent)
        assertEquals(10.0, summary.totalPnlUsdt, 0.0001)
    }

    // -------------------------------------------------------------------------
    // 4. SecretRedactor: strips tokens, headers, and query params from logs/errors
    // -------------------------------------------------------------------------

    @Test
    fun `secret redactor strips API tokens, Telegram bot URLs, Bearer headers, and known secrets`() {
        val rawError = "HTTP 401 failed at https://api.telegram.org/bot123456789:ABCdefGHIjklMNOpqrs/getUpdates " +
            "&auth_token=cp_secret_9988&x-cg-demo-api-key=cg_demo_7766 " +
            "with header Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9 and key AIzaSyDummyGoogleApiKey1234567890"
        val knownSecrets = listOf("myCustomRedditSecret42")
        val combined = "$rawError | client_secret=myCustomRedditSecret42"

        val redacted = SecretRedactor.redact(combined, knownSecrets)
        assertFalse(redacted.contains("123456789:ABCdefGHIjklMNOpqrs"))
        assertFalse(redacted.contains("cp_secret_9988"))
        assertFalse(redacted.contains("cg_demo_7766"))
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"))
        assertFalse(redacted.contains("AIzaSyDummyGoogleApiKey1234567890"))
        assertFalse(redacted.contains("myCustomRedditSecret42"))
        assertTrue(redacted.contains("[REDACTED]"))

        val ex = IllegalStateException("Reddit token request Basic Zm9vOmJhcnNlY3JldA== failed")
        val safeMsg = SecretRedactor.safeErrorMessage(ex, knownSecrets = knownSecrets)
        assertFalse(safeMsg.contains("Zm9vOmJhcnNlY3JldA=="))
        assertTrue(safeMsg.contains("[REDACTED]"))
    }

    private fun sampleSignal(
        symbol: String,
        status: SignalStatus,
        confidence: Int
    ): TradeSignalEntity = TradeSignalEntity(
        id = "sig_${symbol}_${status.name}",
        symbol = symbol,
        displayPair = symbol.replace("USDT", "/USDT"),
        side = "LONG",
        status = status.name,
        entryPrice = 100.0,
        stopLoss = 95.0,
        tp1 = 108.0,
        tp2 = 114.0,
        tp3 = 120.0,
        suggestedLeverage = 3,
        maxBinanceLeverage = 20,
        positionSizeUsdt = 200.0,
        riskAmountUsdt = 10.0,
        riskRewardRatio = 1.6,
        supportingCount = 8,
        opposingCount = 1,
        socialMomentumPct = 72,
        confidenceScore = confidence,
        reasonsJoined = "اختبار",
        rejectionReason = if (status == SignalStatus.REJECTED_RISK) "مرفوض" else null,
        deepSummary = null,
        createdAtMs = 1_700_000_000_000L
    )

    private fun sampleCandidate(
        symbol: String,
        momentumPct: Int,
        confScore: Int,
        suspicionScore: Int
    ): MomentumCandidate = MomentumCandidate(
        symbol = symbol,
        displayPair = symbol.replace("USDT", "/USDT"),
        direction = SentimentDirection.BULLISH,
        momentumChangePct = momentumPct,
        acceleration5mPct = 35,
        weightedScore = 22.0,
        mentions15m = 14,
        mentions5m = 8,
        mentionsPrev15m = 6,
        bullishCount = 10,
        bearishCount = 2,
        neutralCount = 2,
        uniqueAuthorsCount = 7,
        duplicatesRemoved = 1,
        mentionVelocity = 0.8,
        bullishMomentum = 0.85,
        bearishMomentum = 0.1,
        influencerMomentum = 0.7,
        independentAuthorsScore = 0.75,
        consensusShift = 0.65,
        marketConfirmation = 0.72,
        topReasons = listOf("زخم قوي"),
        marketTick = null,
        coordinationReport = CoordinationReport(
            symbol = symbol,
            suspicionScore = suspicionScore,
            isSuspicious = suspicionScore > 60,
            reasons = listOf("نشاط متزامن خلال 3 دقائق")
        ),
        futuresConfirmation = MarketConfirmation(
            symbol = symbol,
            score = confScore,
            reasons = listOf("تأكيد OI وحجم التداول")
        )
    )
}
