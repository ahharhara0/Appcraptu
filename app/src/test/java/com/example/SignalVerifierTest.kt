package com.example

import com.example.data.local.CreatorEntity
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.data.remote.RawSquarePostInput
import com.example.engine.KlineCandle
import com.example.engine.LightweightAiEngine
import com.example.engine.MomentumScannerEngine
import com.example.engine.SignalVerifierEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalVerifierTest {

    private val verifier = SignalVerifierEngine()
    private val aiEngine = LightweightAiEngine()
    private val scanner = MomentumScannerEngine()

    private val t0 = 1_700_000_000_000L
    private val m = 60_000L

    @Test
    fun longCall_hitsTpBeforeSl_resolvesAsHitTp() {
        val call = TrackedCall(
            id = "c1",
            creatorId = "@alpha",
            symbol = "SOLUSDT",
            direction = "LONG",
            entryPrice = 100.0,
            tp = 105.0,
            sl = 97.0,
            postedAt = t0
        )
        val candles = listOf(
            KlineCandle(t0, 100.0, 102.0, 98.5, 101.0, t0 + 1 * m - 1),
            KlineCandle(t0 + 1 * m, 101.0, 105.5, 100.5, 104.8, t0 + 2 * m - 1),
            KlineCandle(t0 + 2 * m, 104.8, 105.0, 96.0, 96.5, t0 + 3 * m - 1)
        )

        val result = verifier.evaluate(call, candles, nowMs = t0 + 5 * m)
        assertEquals(TrackedCallStatus.HIT_TP.name, result.status)
        assertEquals(105.0, result.resolvedPrice ?: 0.0, 0.001)
        assertEquals(t0 + 2 * m - 1, result.resolvedAt)
    }

    @Test
    fun shortCall_hitsSlBeforeTp_resolvesAsHitSl() {
        val call = TrackedCall(
            id = "c2",
            creatorId = "@short_king",
            symbol = "DOGEUSDT",
            direction = "SHORT",
            entryPrice = 0.20,
            tp = 0.18,
            sl = 0.21,
            postedAt = t0
        )
        val candles = listOf(
            KlineCandle(t0, 0.20, 0.205, 0.195, 0.202, t0 + 1 * m - 1),
            KlineCandle(t0 + 1 * m, 0.202, 0.212, 0.200, 0.209, t0 + 2 * m - 1),
            KlineCandle(t0 + 2 * m, 0.209, 0.209, 0.175, 0.178, t0 + 3 * m - 1)
        )

        val result = verifier.evaluate(call, candles, nowMs = t0 + 5 * m)
        assertEquals(TrackedCallStatus.HIT_SL.name, result.status)
        assertEquals(0.21, result.resolvedPrice ?: 0.0, 0.0001)
    }

    @Test
    fun sameCandleTouchesBothTpAndSl_conservativelyResolvesAsHitSl_forLongAndShort() {
        val longCall = TrackedCall(
            id = "c_tie_long",
            creatorId = "@alpha",
            symbol = "ETHUSDT",
            direction = "LONG",
            entryPrice = 3000.0,
            tp = 3060.0,
            sl = 2970.0,
            postedAt = t0
        )
        val shortCall = TrackedCall(
            id = "c_tie_short",
            creatorId = "@alpha",
            symbol = "ETHUSDT",
            direction = "SHORT",
            entryPrice = 3000.0,
            tp = 2940.0,
            sl = 3030.0,
            postedAt = t0
        )
        // Wild volatility 1m candle touching 2930..3070 (both TP and SL for both directions)
        val volatileCandle = listOf(
            KlineCandle(t0, 3000.0, 3070.0, 2930.0, 3010.0, t0 + 1 * m - 1)
        )

        val longRes = verifier.evaluate(longCall, volatileCandle, nowMs = t0 + 2 * m)
        val shortRes = verifier.evaluate(shortCall, volatileCandle, nowMs = t0 + 2 * m)

        assertEquals(TrackedCallStatus.HIT_SL.name, longRes.status)
        assertEquals(2970.0, longRes.resolvedPrice ?: 0.0, 0.001)

        assertEquals(TrackedCallStatus.HIT_SL.name, shortRes.status)
        assertEquals(3030.0, shortRes.resolvedPrice ?: 0.0, 0.001)
    }

    @Test
    fun callExpiresAfter24HoursWithoutHit_resolvesAsExpired() {
        val expires = t0 + 24L * 60L * 60L * 1000L
        val call = TrackedCall(
            id = "c_exp",
            creatorId = "@alpha",
            symbol = "BTCUSDT",
            direction = "LONG",
            entryPrice = 90_000.0,
            tp = 93_000.0,
            sl = 88_000.0,
            postedAt = t0,
            expiresAt = expires
        )
        val candles = listOf(
            KlineCandle(t0, 90_000.0, 91_200.0, 89_500.0, 90_800.0, t0 + 1 * m - 1),
            KlineCandle(expires - 1 * m, 90_800.0, 91_000.0, 90_100.0, 90_450.0, expires - 1)
        )

        val beforeExpiry = verifier.evaluate(call, candles, nowMs = expires - 10_000L)
        assertEquals(TrackedCallStatus.OPEN.name, beforeExpiry.status)

        val afterExpiry = verifier.evaluate(call, candles, nowMs = expires + 1_000L)
        assertEquals(TrackedCallStatus.EXPIRED.name, afterExpiry.status)
        assertEquals(90_450.0, afterExpiry.resolvedPrice ?: 0.0, 0.01)
    }

    @Test
    fun autoRecordTrackedCall_usesBinancePriceWhenEntryMissing() {
        val processed = aiEngine.processBatch(
            listOf(
                RawSquarePostInput(
                    id = "p_valid",
                    authorHandle = "@tester",
                    authorDisplayName = "Tester",
                    authorFollowers = 1000,
                    isVerifiedCreator = false,
                    text = "SOL bullish breakout TP 160 SL 142 on 15m",
                    createdAtMs = t0,
                    sourceLabel = "Test"
                ),
                RawSquarePostInput(
                    id = "p_no_sl",
                    authorHandle = "@tester",
                    authorDisplayName = "Tester",
                    authorFollowers = 1000,
                    isVerifiedCreator = false,
                    text = "SOL bullish breakout TP 160",
                    createdAtMs = t0,
                    sourceLabel = "Test"
                )
            )
        )

        val callValid = aiEngine.toTrackedCall(processed.first { it.id == "p_valid" }, binancePriceAtPostTime = 150.0)
        assertNotNull(callValid)
        assertEquals("LONG", callValid!!.direction)
        assertEquals(150.0, callValid.entryPrice, 0.001)
        assertEquals(160.0, callValid.tp, 0.001)
        assertEquals(142.0, callValid.sl, 0.001)

        val callMissingSl = aiEngine.toTrackedCall(processed.first { it.id == "p_no_sl" }, binancePriceAtPostTime = 150.0)
        assertNull(callMissingSl)
    }

    @Test
    fun bayesianAuthorWeight_andCreatorStatsRecomputation() {
        val newAccount = CreatorEntity(
            handle = "@newbie",
            displayName = "Newbie",
            followers = 100,
            isVerified = false,
            totalCalls = 0,
            correctCalls = 0,
            wrongCalls = 0,
            pendingCalls = 0,
            expiredCalls = 0,
            avgRealizedRr = 0.0,
            avgConfidence = 0.6,
            primaryBias = "BULLISH",
            spamFlags = 0,
            lastActiveMs = t0
        )
        assertEquals(0.30, scanner.computeAuthorWeight(newAccount), 0.001)
        assertTrue(newAccount.isSmallSample)

        val proven = newAccount.copy(handle = "@pro", correctCalls = 9, wrongCalls = 2, expiredCalls = 1)
        // (9 + 2) / (11 + 4) = 11 / 15 = 0.7333...
        assertEquals(11.0 / 15.0, scanner.computeAuthorWeight(proven), 0.0001)
        assertFalse(proven.isSmallSample)

        val calls = listOf(
            TrackedCall("1", "@pro", "SOLUSDT", "LONG", 100.0, 104.0, 98.0, t0, status = TrackedCallStatus.HIT_TP.name, resolvedAt = t0 + m, resolvedPrice = 104.0), // +2.0R
            TrackedCall("2", "@pro", "SOLUSDT", "LONG", 100.0, 104.0, 98.0, t0, status = TrackedCallStatus.HIT_SL.name, resolvedAt = t0 + m, resolvedPrice = 98.0) // -1.0R
        )
        val recomputed = verifier.recomputeCreatorStats(mapOf("@pro" to proven), calls).first()
        assertEquals(1, recomputed.correctCalls)
        assertEquals(1, recomputed.wrongCalls)
        assertEquals(0.5, recomputed.avgRealizedRr, 0.001)
    }
}
