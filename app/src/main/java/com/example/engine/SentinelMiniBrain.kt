package com.example.engine

import com.example.domain.model.BtcRegimeSnapshot
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.LiquidityOrderFlowSnapshot
import com.example.domain.model.MarketTick
import com.example.domain.model.MoveShapeType
import com.example.domain.model.MoveStructureAnalysis
import com.example.domain.model.NeuralAiPrediction
import com.example.domain.model.NeuralTrainingStatus
import com.example.domain.model.SignalSide
import com.example.domain.model.TimeframeAnalysis
import com.example.domain.model.TimeframeTrend
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Sentinel-MiniNet-v2: Embedded On-Device Neural Quantitative Model.
 *
 * Pure Kotlin 16 -> 24 (ReLU) -> 12 (ReLU) -> 3 (Softmax + Sigmoid) Multi-Layer Perceptron
 * executing 100% locally in < 2ms with zero cloud dependency or model download.
 *
 * Predicts:
 *  - pContinuation: probability the active short-term move continues smoothly
 *  - pReversal: probability of exhaustion / mean-reversion pullback
 *  - rawWinProbPct: neural win likelihood before online Bayesian CalibrationEngine adjustment
 */
class SentinelMiniBrain {

    companion object {
        const val INPUT_DIM = 16
        private const val HIDDEN1_DIM = 24
        private const val HIDDEN2_DIM = 12
        private const val OUTPUT_DIM = 3
        const val MODEL_VERSION = "Sentinel-MiniNet-v2 (MLP 16→24→12→3)"
        private val moshi: Moshi by lazy {
            Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        }
        private val profileAdapter by lazy {
            moshi.adapter(OnlineWeightProfileDto::class.java)
        }
    }

    private data class OnlineWeightProfileDto(
        val w3: List<List<Double>> = emptyList(),
        val b3: List<Double> = emptyList(),
        val epochs: Int = 0,
        val samples: Int = 0,
        val updatedAtMs: Long = 0L,
        val avgLoss: Double = 0.0,
        val topFactorAr: String = ""
    )

    /**
     * 16 normalized features in [-1.0, 1.0]:
     *  0: dirMove24h            (-1..+1 scaled by 30%)
     *  1: dirLast1hShare        (0..1 if aligned single-hour spike share)
     *  2: stepwiseQuality       (+1 stepwise, -1 sharp single spike)
     *  3: vwapDistAligned       (signed distance from VWAP in ATR, clamped [-3, 3]/3)
     *  4: rsiCentered           ((rsi - 50)/50 * sideSign)
     *  5: adxNorm               ((adx - 20)/30 clamped [-1, 1])
     *  6: mtfAlignment          (-1..+1 trend agreement across 5m/15m/1h/4h)
     *  7: oiMomentum            (oiChange15m / 5% clamped [-1, 1])
     *  8: fundingContrarian     (-fundingPct * 10 * sideSign, crowded warning negative)
     *  9: takerFlowAligned      (((takerBuyPct - 50)/20) * sideSign)
     * 10: orderBookImbAligned   ((orderBookImbPct / 50) * sideSign)
     * 11: topWhaleBiasAligned   (((topTraderLongPct - 50)/25) * sideSign)
     * 12: crossExchangeScore    (crossExchangeAgreementScore / 100 * sideSign)
     * 13: basisHealth           (basisPct * sideSign, clamped [-1, 1])
     * 14: btcMacroRegime        (BTC trend alignment + BTC.D alt safety in [-1, 1])
     * 15: socialCleanQuality    (social momentum minus suspicion penalty in [-1, 1])
     */
    data class FeatureVector(
        val values: DoubleArray,
        val labelsAr: List<String>
    )

    data class OnlineTrainingSample(
        val features: DoubleArray,
        val isWin: Boolean,
        val realizedRr: Double
    )

    data class OnlineWeightProfile(
        val deltaW3: Array<DoubleArray> = Array(OUTPUT_DIM) { DoubleArray(HIDDEN2_DIM) },
        val deltaB3: DoubleArray = DoubleArray(OUTPUT_DIM),
        val epochUpdates: Int = 0,
        val trainingSamplesCount: Int = 0,
        val lastUpdatedMs: Long = 0L,
        val averageLoss: Double = 0.0,
        val topLearnedFactorAr: String = "الأوزان الأساسية (جاهز للتدريب الذاتي)"
    ) {
        fun toStatus(): NeuralTrainingStatus = NeuralTrainingStatus(
            epochUpdates = epochUpdates,
            trainingSamplesCount = trainingSamplesCount,
            lastUpdatedMs = lastUpdatedMs,
            topLearnedFactorAr = topLearnedFactorAr,
            averageLoss = averageLoss
        )
    }

    // Layer 1: 24 x 16 weights engineered over quantitative alpha factors
    // Neurons 0..7 specialize in Trend Continuation + Order Flow
    // Neurons 8..15 specialize in Liquidity/Crowding Reversal & Overextension
    // Neurons 16..23 specialize in Cross-Exchange / Whale / Macro / On-Chain Confluence
    private val w1: Array<DoubleArray> = Array(HIDDEN1_DIM) { h ->
        DoubleArray(INPUT_DIM) { f ->
            when (h) {
                0 -> when (f) { 2 -> 0.72; 5 -> 0.55; 6 -> 0.85; 7 -> 0.62; 9 -> 0.58; else -> 0.05 }
                1 -> when (f) { 0 -> 0.48; 3 -> -0.38; 4 -> 0.25; 6 -> 0.68; 10 -> 0.52; else -> 0.04 }
                2 -> when (f) { 7 -> 0.75; 9 -> 0.78; 10 -> 0.65; 11 -> 0.55; 12 -> 0.45; else -> 0.02 }
                3 -> when (f) { 2 -> 0.60; 5 -> 0.45; 6 -> 0.70; 14 -> 0.62; 15 -> 0.48; else -> 0.03 }
                4 -> when (f) { 1 -> -0.68; 2 -> 0.80; 3 -> -0.45; 9 -> 0.55; 13 -> 0.35; else -> 0.02 }
                5 -> when (f) { 4 -> -0.42; 7 -> 0.52; 10 -> 0.48; 11 -> 0.64; 14 -> 0.50; else -> 0.03 }
                6 -> when (f) { 6 -> 0.65; 8 -> 0.45; 9 -> 0.50; 12 -> 0.72; 15 -> 0.38; else -> 0.02 }
                7 -> when (f) { 0 -> 0.35; 2 -> 0.50; 5 -> 0.65; 7 -> 0.48; 10 -> 0.40; else -> 0.02 }

                8 -> when (f) { 1 -> 0.82; 2 -> -0.70; 3 -> 0.88; 4 -> 0.76; 8 -> -0.62; else -> -0.02 }
                9 -> when (f) { 3 -> 0.74; 4 -> 0.68; 8 -> -0.78; 9 -> -0.55; 10 -> -0.50; else -> -0.02 }
                10 -> when (f) { 1 -> 0.65; 3 -> 0.62; 11 -> -0.65; 14 -> -0.58; 15 -> -0.45; else -> -0.01 }
                11 -> when (f) { 4 -> 0.80; 7 -> -0.48; 8 -> -0.70; 9 -> -0.60; 12 -> -0.42; else -> 0.0 }
                12 -> when (f) { 0 -> 0.55; 1 -> 0.72; 3 -> 0.66; 10 -> -0.48; 13 -> -0.40; else -> 0.0 }
                13 -> when (f) { 2 -> -0.62; 4 -> 0.52; 6 -> -0.58; 8 -> -0.54; 15 -> -0.52; else -> 0.0 }
                14 -> when (f) { 3 -> 0.58; 5 -> -0.35; 9 -> -0.62; 11 -> -0.50; 14 -> -0.46; else -> 0.0 }
                15 -> when (f) { 1 -> 0.60; 4 -> 0.64; 7 -> -0.55; 10 -> -0.58; 12 -> -0.50; else -> 0.0 }

                16 -> when (f) { 10 -> 0.78; 11 -> 0.72; 12 -> 0.68; 13 -> 0.42; 14 -> 0.54; else -> 0.03 }
                17 -> when (f) { 6 -> 0.52; 7 -> 0.58; 9 -> 0.62; 10 -> 0.56; 12 -> 0.60; else -> 0.02 }
                18 -> when (f) { 8 -> 0.55; 11 -> 0.66; 14 -> 0.70; 15 -> 0.58; else -> 0.02 }
                19 -> when (f) { 2 -> 0.45; 3 -> -0.40; 10 -> 0.62; 12 -> 0.55; 14 -> 0.52; else -> 0.02 }
                20 -> when (f) { 5 -> 0.48; 7 -> 0.60; 9 -> 0.45; 11 -> 0.52; 13 -> 0.48; else -> 0.02 }
                21 -> when (f) { 4 -> -0.35; 8 -> 0.60; 10 -> 0.50; 12 -> 0.64; 15 -> 0.44; else -> 0.02 }
                22 -> when (f) { 1 -> -0.42; 6 -> 0.58; 9 -> 0.55; 11 -> 0.48; 14 -> 0.60; else -> 0.02 }
                else -> when (f) { 2 -> 0.52; 7 -> 0.46; 10 -> 0.54; 12 -> 0.50; 15 -> 0.56; else -> 0.02 }
            }
        }
    }
    private val b1: DoubleArray = DoubleArray(HIDDEN1_DIM) { h ->
        when (h) {
            in 0..7 -> -0.15
            in 8..15 -> -0.22
            else -> -0.10
        }
    }

    // Layer 2: 12 x 24
    private val w2: Array<DoubleArray> = Array(HIDDEN2_DIM) { m ->
        DoubleArray(HIDDEN1_DIM) { h ->
            when {
                m < 4 && h < 8 -> 0.42
                m < 4 && h in 16..23 -> 0.28
                m < 4 && h in 8..15 -> -0.24

                m in 4..7 && h in 8..15 -> 0.48
                m in 4..7 && h < 8 -> -0.22
                m in 4..7 && h in 16..23 -> -0.12

                m >= 8 && h < 8 -> 0.36
                m >= 8 && h in 16..23 -> 0.44
                else -> -0.32
            }
        }
    }
    private val b2: DoubleArray = DoubleArray(HIDDEN2_DIM) { m ->
        when {
            m < 4 -> -0.12
            m in 4..7 -> -0.18
            else -> -0.08
        }
    }

    // Output Layer: 3 x 12 -> [logitContinuation, logitReversal, logitWinProb]
    private val w3: Array<DoubleArray> = arrayOf(
        // Continuation logit
        doubleArrayOf(0.55, 0.50, 0.48, 0.44, -0.35, -0.30, -0.28, -0.25, 0.40, 0.38, 0.36, 0.34),
        // Reversal logit
        doubleArrayOf(-0.32, -0.28, -0.26, -0.24, 0.62, 0.58, 0.54, 0.50, -0.28, -0.26, -0.24, -0.22),
        // Raw win-rate logit
        doubleArrayOf(0.38, 0.34, 0.32, 0.30, -0.34, -0.30, -0.28, -0.26, 0.46, 0.44, 0.42, 0.40)
    )
    private val b3: DoubleArray = doubleArrayOf(0.08, -0.14, 0.10)

    fun predict(
        features: FeatureVector,
        side: SignalSide,
        tier: String = "B",
        setupType: String = "SCANNER",
        calibrationProfile: CalibrationProfileSummary? = null,
        calibrationEngine: CalibrationEngine = CalibrationEngine(),
        onlineProfile: OnlineWeightProfile? = null,
        nowMs: Long = System.currentTimeMillis()
    ): NeuralAiPrediction {
        val startNs = System.nanoTime()

        val (_, h2) = forwardHidden(features.values)

        // Output layer logits (base weights + adaptive online deltas)
        val logits = DoubleArray(OUTPUT_DIM)
        val dW3 = onlineProfile?.deltaW3
        val dB3 = onlineProfile?.deltaB3
        for (i in 0 until OUTPUT_DIM) {
            var acc = b3[i] + (dB3?.getOrNull(i) ?: 0.0)
            val row = w3[i]
            val dRow = dW3?.getOrNull(i)
            for (j in 0 until HIDDEN2_DIM) {
                acc += (row[j] + (dRow?.getOrNull(j) ?: 0.0)) * h2[j]
            }
            logits[i] = acc
        }

        // 2-class Softmax for Continuation vs Reversal
        val maxLogit = max(logits[0], logits[1])
        val expCont = exp((logits[0] - maxLogit).coerceIn(-12.0, 12.0))
        val expRev = exp((logits[1] - maxLogit).coerceIn(-12.0, 12.0))
        val denom = (expCont + expRev).coerceAtLeast(1e-9)
        val pCont = (expCont / denom).coerceIn(0.05, 0.95)
        val pRev = (expRev / denom).coerceIn(0.05, 0.95)

        // Sigmoid win probability scaled conservatively to realistic trading band [24%..82%]
        val sigWin = 1.0 / (1.0 + exp(-logits[2].coerceIn(-6.0, 6.0)))
        val rawWinPct = (24.0 + sigWin * 58.0).roundToInt().coerceIn(24, 82)

        val (calibratedPct, calBadge) = calibrationEngine.calibrateProbability(
            rawNeuralProbPct = rawWinPct,
            tier = tier,
            setupType = setupType,
            profile = calibrationProfile ?: CalibrationProfileSummary(),
            timestampMs = nowMs
        )

        val drivers = extractTopDrivers(features, side)
        val latencyMicros = ((System.nanoTime() - startNs) / 1000L).coerceAtLeast(1L)

        return NeuralAiPrediction(
            pContinuation = pCont,
            pReversal = pRev,
            rawWinProbPct = rawWinPct,
            calibratedWinProbPct = calibratedPct,
            calibrationLabelAr = calBadge,
            calibrationSamplesCount = calibrationProfile?.resolvedTotal ?: 0,
            modelVersion = MODEL_VERSION,
            inferenceLatencyMicros = latencyMicros,
            topDriversAr = drivers
        )
    }

    /**
     * Performs L2-regularized online SGD updates on the output layer (w3/b3) from resolved trades.
     * Adapts continuation, reversal, and win-probability logits locally without unstable weight drift.
     */
    fun trainIncrementalBatch(
        currentProfile: OnlineWeightProfile,
        samples: List<OnlineTrainingSample>,
        learningRate: Double = 0.045,
        l2Penalty: Double = 0.012,
        nowMs: Long = System.currentTimeMillis()
    ): OnlineWeightProfile {
        if (samples.isEmpty()) return currentProfile
        val dW3 = Array(OUTPUT_DIM) { r -> currentProfile.deltaW3[r].copyOf() }
        val dB3 = currentProfile.deltaB3.copyOf()

        var lossSum = 0.0
        for (sample in samples) {
            if (sample.features.size != INPUT_DIM) continue
            val (_, h2) = forwardHidden(sample.features)

            val logits = DoubleArray(OUTPUT_DIM)
            for (i in 0 until OUTPUT_DIM) {
                var acc = b3[i] + dB3[i]
                for (j in 0 until HIDDEN2_DIM) {
                    acc += (w3[i][j] + dW3[i][j]) * h2[j]
                }
                logits[i] = acc
            }

            // Target win probability [0.15..0.90] scaled smoothly with realizedRr
            val winTarget = if (sample.isWin) {
                (0.76 + (sample.realizedRr.coerceIn(0.5, 3.0) - 1.0) * 0.07).coerceIn(0.72, 0.92)
            } else {
                0.15
            }
            val predWin = (1.0 / (1.0 + exp(-logits[2].coerceIn(-6.0, 6.0)))).coerceIn(1e-4, 1.0 - 1e-4)
            val errWin = predWin - winTarget
            lossSum += -(winTarget * ln(predWin) + (1.0 - winTarget) * ln(1.0 - predWin))

            // Continuation target matches win outcome, Reversal target inversely
            val maxLogit = max(logits[0], logits[1])
            val expCont = exp((logits[0] - maxLogit).coerceIn(-12.0, 12.0))
            val expRev = exp((logits[1] - maxLogit).coerceIn(-12.0, 12.0))
            val denom = (expCont + expRev).coerceAtLeast(1e-9)
            val pCont = expCont / denom
            val pRev = expRev / denom
            val errCont = pCont - (if (sample.isWin) 0.80 else 0.25)
            val errRev = pRev - (if (sample.isWin) 0.20 else 0.75)

            val errs = doubleArrayOf(errCont * 0.55, errRev * 0.55, errWin)
            for (i in 0 until OUTPUT_DIM) {
                dB3[i] = (dB3[i] - learningRate * (errs[i] + l2Penalty * dB3[i])).coerceIn(-0.45, 0.45)
                for (j in 0 until HIDDEN2_DIM) {
                    val grad = errs[i] * h2[j] + l2Penalty * dW3[i][j]
                    dW3[i][j] = (dW3[i][j] - learningRate * grad).coerceIn(-0.45, 0.45)
                }
            }
        }

        val factorLabel = describeTopLearnedCluster(dW3[2])
        return OnlineWeightProfile(
            deltaW3 = dW3,
            deltaB3 = dB3,
            epochUpdates = currentProfile.epochUpdates + 1,
            trainingSamplesCount = currentProfile.trainingSamplesCount + samples.size,
            lastUpdatedMs = nowMs,
            averageLoss = lossSum / samples.size.toDouble().coerceAtLeast(1.0),
            topLearnedFactorAr = factorLabel
        )
    }

    fun serializeProfile(profile: OnlineWeightProfile): String {
        val dto = OnlineWeightProfileDto(
            w3 = profile.deltaW3.map { it.toList() },
            b3 = profile.deltaB3.toList(),
            epochs = profile.epochUpdates,
            samples = profile.trainingSamplesCount,
            updatedAtMs = profile.lastUpdatedMs,
            avgLoss = profile.averageLoss,
            topFactorAr = profile.topLearnedFactorAr
        )
        return profileAdapter.toJson(dto)
    }

    fun deserializeProfile(json: String?): OnlineWeightProfile {
        if (json.isNullOrBlank()) return OnlineWeightProfile()
        return runCatching {
            val dto = profileAdapter.fromJson(json) ?: return@runCatching OnlineWeightProfile()
            val dW3 = Array(OUTPUT_DIM) { DoubleArray(HIDDEN2_DIM) }
            for (i in 0 until minOf(OUTPUT_DIM, dto.w3.size)) {
                val row = dto.w3[i]
                for (j in 0 until minOf(HIDDEN2_DIM, row.size)) {
                    dW3[i][j] = row[j].coerceIn(-0.45, 0.45)
                }
            }
            val dB3 = DoubleArray(OUTPUT_DIM)
            for (i in 0 until minOf(OUTPUT_DIM, dto.b3.size)) {
                dB3[i] = dto.b3[i].coerceIn(-0.45, 0.45)
            }
            OnlineWeightProfile(
                deltaW3 = dW3,
                deltaB3 = dB3,
                epochUpdates = dto.epochs.coerceAtLeast(0),
                trainingSamplesCount = dto.samples.coerceAtLeast(0),
                lastUpdatedMs = dto.updatedAtMs.coerceAtLeast(0L),
                averageLoss = dto.avgLoss.coerceAtLeast(0.0),
                topLearnedFactorAr = dto.topFactorAr
                    .ifBlank { "الأوزان الأساسية (جاهز للتدريب الذاتي)" }
            )
        }.getOrDefault(OnlineWeightProfile())
    }

    private fun forwardHidden(input: DoubleArray): Pair<DoubleArray, DoubleArray> {
        val h1 = DoubleArray(HIDDEN1_DIM)
        for (i in 0 until HIDDEN1_DIM) {
            var acc = b1[i]
            val row = w1[i]
            for (j in 0 until INPUT_DIM) {
                acc += row[j] * input[j]
            }
            h1[i] = max(0.0, acc)
        }
        val h2 = DoubleArray(HIDDEN2_DIM)
        for (i in 0 until HIDDEN2_DIM) {
            var acc = b2[i]
            val row = w2[i]
            for (j in 0 until HIDDEN1_DIM) {
                acc += row[j] * h1[j]
            }
            h2[i] = max(0.0, acc)
        }
        return h1 to h2
    }

    private fun describeTopLearnedCluster(winRowDelta: DoubleArray): String {
        val contShift = (0..3).sumOf { winRowDelta[it] }
        val revShift = (4..7).sumOf { winRowDelta[it] }
        val whaleShift = (8..11).sumOf { winRowDelta[it] }
        val ranked = listOf(
            abs(contShift) to if (contShift >= 0) "تعزيز أوزان الاستمرار وتوافق الأطر" else "تشديد فلترة مطاردة الاستمرار",
            abs(revShift) to if (revShift >= 0) "تعزيز كشف التشبّع والارتداد" else "تخفيف وزن الارتداد المبكر",
            abs(whaleShift) to if (whaleShift >= 0) "رفع وزن تدفق الحيتان وتوافق المنصات" else "موازنة وزن تدفق الحيتان"
        ).maxByOrNull { it.first }
        return if (ranked != null && ranked.first > 0.005) {
            ranked.second
        } else {
            "معايرة متوازنة مع نتائج الصفقات"
        }
    }

    fun buildFeaturesFromTick(
        tick: MarketTick,
        side: SignalSide,
        btcRegime: BtcRegimeSnapshot? = null,
        macro: GlobalMacroSnapshot? = null,
        socialMomentumPct: Int = 0,
        suspicionScore: Int = 0
    ): FeatureVector {
        val sideSign = if (side == SignalSide.LONG) 1.0 else -1.0
        val f = DoubleArray(INPUT_DIM)

        f[0] = ((tick.priceChangePercent24h / 30.0) * sideSign).coerceIn(-1.0, 1.0)
        f[1] = (kotlin.math.abs(tick.priceChange1hPct ?: tick.priceChange15mPct) / 12.0).coerceIn(0.0, 1.0)
        f[2] = if (kotlin.math.abs(tick.priceChange1hPct ?: 0.0) > 6.5) -0.45 else 0.55
        f[3] = (((tick.vwapDistancePct ?: 0.0) / 3.0) * sideSign).coerceIn(-1.0, 1.0)
        f[4] = ((((tick.rsi15m ?: 50.0) - 50.0) / 50.0) * sideSign).coerceIn(-1.0, 1.0)
        f[5] = (((tick.adx15m ?: 22.0) - 18.0) / 30.0).coerceIn(-1.0, 1.0)

        val p15 = tick.priceChange15mPct * sideSign
        val p1h = (tick.priceChange1hPct ?: tick.priceChange15mPct) * sideSign
        f[6] = ((if (p15 > 0) 0.5 else -0.4) + (if (p1h > 0) 0.5 else -0.4)).coerceIn(-1.0, 1.0)
        f[7] = ((tick.oiChange15mPct ?: 0.0) / 4.5).coerceIn(-1.0, 1.0)
        f[8] = (-(tick.fundingRate * 100.0) * 10.0 * sideSign).coerceIn(-1.0, 1.0)

        val takerBuyPct = tick.takerBuySellRatio?.let { (it / (1.0 + it)) * 100.0 } ?: 50.0
        f[9] = (((takerBuyPct - 50.0) / 20.0) * sideSign).coerceIn(-1.0, 1.0)
        f[10] = (((tick.orderBookImbalancePct ?: 0.0) / 45.0) * sideSign).coerceIn(-1.0, 1.0)
        f[11] = ((((tick.topTraderLongAccountRatioPct ?: 50.0) - 50.0) / 22.0) * sideSign).coerceIn(-1.0, 1.0)
        f[12] = (((tick.crossExchangeAgreementScore ?: 0) / 100.0) * sideSign).coerceIn(-1.0, 1.0)
        f[13] = ((tick.basisPercent ?: 0.0) * 2.0 * sideSign).coerceIn(-1.0, 1.0)

        val btcScore = when {
            btcRegime == null -> 0.0
            side == SignalSide.LONG && btcRegime.trend1h == TimeframeTrend.UP -> 0.65
            side == SignalSide.LONG && btcRegime.trend1h == TimeframeTrend.DOWN -> -0.70
            side == SignalSide.SHORT && btcRegime.trend1h == TimeframeTrend.DOWN -> 0.65
            side == SignalSide.SHORT && btcRegime.trend1h == TimeframeTrend.UP -> -0.70
            else -> 0.10
        }
        val domPenalty = if (side == SignalSide.LONG && !tick.symbol.startsWith("BTC") && macro?.isBtcDominanceRiskyForAlts == true) {
            -0.30
        } else 0.0
        f[14] = (btcScore + domPenalty).coerceIn(-1.0, 1.0)

        val socNorm = ((socialMomentumPct / 120.0) - (suspicionScore / 80.0)).coerceIn(-1.0, 1.0)
        f[15] = socNorm

        return FeatureVector(values = f, labelsAr = defaultLabelsAr(tick))
    }

    fun buildFeaturesFromMover(
        side: SignalSide,
        moveStructure: MoveStructureAnalysis,
        timeframes: List<TimeframeAnalysis>,
        liquidityFlow: LiquidityOrderFlowSnapshot,
        btcRegime: BtcRegimeSnapshot,
        suspicionScore: Int,
        socialAccelPct: Int,
        symbol: String
    ): FeatureVector {
        val sideSign = if (side == SignalSide.LONG) 1.0 else -1.0
        val tfMap = timeframes.associateBy { it.timeframe }
        val tf5m = tfMap["5m"]
        val tf15m = tfMap["15m"]
        val tf1h = tfMap["1h"]
        val tf4h = tfMap["4h"]
        val f = DoubleArray(INPUT_DIM)

        f[0] = ((moveStructure.move24hPct / 35.0) * sideSign).coerceIn(-1.0, 1.0)
        f[1] = (moveStructure.last1hMoveSharePct / 100.0).coerceIn(0.0, 1.0)
        f[2] = if (moveStructure.shapeType == MoveShapeType.STEPWISE) 0.85 else -0.75
        f[3] = (((moveStructure.vwapDistanceAtr ?: 0.0) / 3.0) * sideSign).coerceIn(-1.0, 1.0)
        f[4] = ((((tf15m?.rsi14 ?: 50.0) - 50.0) / 50.0) * sideSign).coerceIn(-1.0, 1.0)
        f[5] = (((tf15m?.adx14 ?: 22.0) - 18.0) / 30.0).coerceIn(-1.0, 1.0)

        val expectedTrend = if (side == SignalSide.LONG) TimeframeTrend.UP else TimeframeTrend.DOWN
        val activeTfs = listOfNotNull(tf5m, tf15m, tf1h, tf4h)
        val alignScore = if (activeTfs.isEmpty()) 0.0 else {
            activeTfs.sumOf { tf ->
                when (tf.trend) {
                    expectedTrend -> 1.0
                    TimeframeTrend.SIDEWAYS -> 0.0
                    else -> -1.0
                }
            } / activeTfs.size.toDouble()
        }
        f[6] = alignScore.coerceIn(-1.0, 1.0)
        f[7] = ((liquidityFlow.oiChange15mPct ?: 0.0) / 4.5).coerceIn(-1.0, 1.0)
        f[8] = (-(liquidityFlow.fundingRatePct ?: 0.0) * 10.0 * sideSign).coerceIn(-1.0, 1.0)
        f[9] = ((((liquidityFlow.takerBuyRatioPct ?: 50.0) - 50.0) / 20.0) * sideSign).coerceIn(-1.0, 1.0)
        f[10] = (((liquidityFlow.orderBookImbalancePct ?: 0.0) / 45.0) * sideSign).coerceIn(-1.0, 1.0)
        f[11] = ((((liquidityFlow.topTraderLongPct ?: 50.0) - 50.0) / 22.0) * sideSign).coerceIn(-1.0, 1.0)
        f[12] = (((liquidityFlow.crossExchangeScore ?: 0) / 100.0) * sideSign).coerceIn(-1.0, 1.0)
        f[13] = ((liquidityFlow.basisPct ?: 0.0) * 2.0 * sideSign).coerceIn(-1.0, 1.0)

        val btcAlign = when {
            side == SignalSide.LONG && btcRegime.trend1h == TimeframeTrend.UP && btcRegime.trend4h == TimeframeTrend.UP -> 0.85
            side == SignalSide.SHORT && btcRegime.trend1h == TimeframeTrend.DOWN && btcRegime.trend4h == TimeframeTrend.DOWN -> 0.85
            side == SignalSide.LONG && btcRegime.trend1h == TimeframeTrend.DOWN -> -0.60
            side == SignalSide.SHORT && btcRegime.trend1h == TimeframeTrend.UP -> -0.60
            else -> 0.10
        }
        val domPenalty = if (side == SignalSide.LONG && !symbol.startsWith("BTC") && (btcRegime.btcDominancePct ?: 0.0) >= 57.5) {
            -0.25
        } else 0.0
        f[14] = (btcAlign + domPenalty).coerceIn(-1.0, 1.0)
        f[15] = ((socialAccelPct / 120.0) - (suspicionScore / 80.0)).coerceIn(-1.0, 1.0)

        return FeatureVector(values = f, labelsAr = listOf(
            "زخم 24 ساعة",
            "تركّز حركة الساعة الأخيرة",
            "بنية شموع درجية",
            "البعد عن VWAP",
            "مؤشر القوة RSI",
            "قوة الاتجاه ADX",
            "توافق الأطر المتعددة",
            "توسع العقود المفتوحة OI",
            "تمويل وتزاحم المراكز",
            "تدفق الشراء/البيع Taker",
            "عدم توازن دفتر الأوامر",
            "انحياز كبار المتداولين",
            "توافق Bybit و OKX",
            "فرق الفيوترز عن السبوت",
            "بيئة BTC وهيمنته",
            "جودة الإشارة الاجتماعية"
        ))
    }

    private fun extractTopDrivers(features: FeatureVector, side: SignalSide): List<String> {
        val drivers = mutableListOf<Pair<Double, String>>()
        val vals = features.values
        val labels = features.labelsAr

        for (i in vals.indices) {
            val v = vals[i]
            val importance = kotlin.math.abs(v)
            if (importance < 0.28) continue
            val desc = when (i) {
                2 -> if (v > 0) "بنية الحركة متدرجة وصحية للاستمرار" else "قفزة حادة في ساعة واحدة ترفع خطر التراجع"
                3 -> if (v > 0.5) "السعر مبتعد عن VWAP باتجاه ${side.label} (انتظار ارتداد أفضل)" else "السعر قريب من منطقة القيمة VWAP"
                6 -> if (v > 0) "توافق قوي للأطر المتعددة مع ${side.label}" else "تباين أو تعارض في الأطر المتعددة"
                7 -> if (v > 0) "دخول سيولة عقود مفتوحة (OI) تؤكد الاتجاه" else "تراجع في العقود المفتوحة"
                9 -> if (v > 0) "سيطرة واضحة لمشتري/بائعي السوق Taker" else "ضغط Taker معاكس للاتجاه"
                10 -> if (v > 0) "دفتر الأوامر يدعم ${side.label} بعمق أكبر" else "دفتر الأوامر يظهر جداراً معاكساً"
                11 -> if (v > 0) "كبار متداولي Binance متمركزون مع ${side.label}" else "كبار المتداولين يميلون للجهة المعاكسة"
                12 -> if (v > 0) "توافق متزامن عبر منصات Bybit و OKX" else "تباين في التمويل والسيولة عبر المنصات"
                14 -> if (v > 0) "بيئة BTC وهيمنة السوق داعمة" else "بيئة BTC أو هيمنته BTC.D تحذّر من ضعف البدائل"
                else -> "${labels.getOrElse(i) { "عامل" }} (${String.format(Locale.US, "%+.2f", v)})"
            }
            drivers.add(importance to desc)
        }
        return drivers.sortedByDescending { it.first }.map { it.second }.distinct().take(3)
    }

    private fun defaultLabelsAr(tick: MarketTick): List<String> = listOf(
        "زخم 24س (${tick.displayPair})",
        "تغير ساعة",
        "توازن الشموع",
        "البعد عن VWAP",
        "RSI(15m)",
        "ADX(15m)",
        "توافق الزخم",
        "تغير OI 15د",
        "معدل التمويل",
        "تدفق Taker",
        "توازن دفتر الأوامر",
        "مراكز الحيتان Top 20%",
        "إجماع Bybit/OKX",
        "Basis %",
        "اتجاه وهيمنة BTC",
        "جودة الزخم الاجتماعي"
    )
}
