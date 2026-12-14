package com.example.engine

import com.example.data.local.CreatorEntity
import com.example.data.local.SocialPostEntity
import com.example.data.remote.BinanceDepthDto
import com.example.domain.model.BtcRegimeSnapshot
import com.example.domain.model.CoinBrief
import com.example.domain.model.DivergenceType
import com.example.domain.model.HistoricalFollowThroughStats
import com.example.domain.model.LiquidityOrderFlowSnapshot
import com.example.domain.model.MoveShapeType
import com.example.domain.model.MoveStructureAnalysis
import com.example.domain.model.MoverAnalysisDetail
import com.example.domain.model.MoverCandidateSeed
import com.example.domain.model.MoverClassification
import com.example.domain.model.MoverSocialSummary
import com.example.domain.model.MoverStatus
import com.example.domain.model.MoverTradeSetup
import com.example.domain.model.RiskSettings
import com.example.domain.model.SentimentDirection
import com.example.domain.model.SignalSide
import com.example.domain.model.TimeframeAnalysis
import com.example.domain.model.TimeframeTrend
import com.example.domain.model.CalibrationProfileSummary
import com.example.domain.model.TradeHorizon
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin analyzer for Movers Scan.
 * Zero Android dependencies so every formula (move structure, self-history without look-ahead bias,
 * liquidity/depth/CVD, classification, rejection rules, pullback limit setup) is unit-testable.
 */
class MoversAnalyzerEngine(
    private val coordinationDetector: CoordinationDetector = CoordinationDetector(),
    private val riskEngine: RiskManagementEngine = RiskManagementEngine(),
    private val miniBrain: SentinelMiniBrain = SentinelMiniBrain(),
    private val calibrationEngine: CalibrationEngine = CalibrationEngine()
) {

    fun computeMoveStructure(
        seed: MoverCandidateSeed,
        candles1h: List<KlineCandle>,
        candles15m: List<KlineCandle>,
        ringChange1hPct: Double? = null
    ): MoveStructureAnalysis {
        val currentPrice = seed.lastPrice
        val last1hChangePct = when {
            ringChange1hPct != null -> ringChange1hPct
            candles1h.size >= 2 -> {
                val prev = candles1h[candles1h.lastIndex - 1].close
                val curr = candles1h.last().close
                if (prev > 0.0) ((curr - prev) / prev) * 100.0 else 0.0
            }
            candles1h.size == 1 -> {
                val c = candles1h.first()
                if (c.open > 0.0) ((c.close - c.open) / c.open) * 100.0 else 0.0
            }
            else -> 0.0
        }

        val abs24h = abs(seed.priceChangePercent24h)
        val sameDirection = (seed.priceChangePercent24h >= 0.0 && last1hChangePct >= 0.0) ||
            (seed.priceChangePercent24h < 0.0 && last1hChangePct < 0.0)
        val last1hSharePct = if (abs24h > 0.05 && sameDirection) {
            ((abs(last1hChangePct) / abs24h) * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }

        // Single Spike vs Stepwise over recent 1h bars
        val recent1h = candles1h.takeLast(24)
        var totalDirectionalDelta = 0.0
        var maxSingleBarDelta = 0.0
        for (c in recent1h) {
            val delta = c.close - c.open
            val aligned = if (seed.isGainer) delta > 0.0 else delta < 0.0
            if (aligned) {
                val mag = abs(delta)
                totalDirectionalDelta += mag
                if (mag > maxSingleBarDelta) maxSingleBarDelta = mag
            }
        }
        val singleBarConcentration = if (totalDirectionalDelta > 0.0) {
            maxSingleBarDelta / totalDirectionalDelta
        } else 0.0

        val shapeType = if (last1hSharePct >= 50.0 || singleBarConcentration >= 0.45) {
            MoveShapeType.SINGLE_SPIKE
        } else {
            MoveShapeType.STEPWISE
        }

        val distFromHigh = if (seed.high24h > 0.0) {
            ((seed.high24h - currentPrice) / seed.high24h * 100.0).coerceAtLeast(0.0)
        } else 0.0
        val distFromLow = if (seed.low24h > 0.0) {
            ((currentPrice - seed.low24h) / seed.low24h * 100.0).coerceAtLeast(0.0)
        } else 0.0

        val vwapWindow = if (candles15m.isNotEmpty()) candles15m.takeLast(48) else candles1h.takeLast(24)
        val vwapPrice = TechnicalIndicators.vwap(vwapWindow)
        val ema20Price = TechnicalIndicators.latestEma(candles15m, 20)
            ?: TechnicalIndicators.latestEma(candles1h, 20)
        val atrValue = TechnicalIndicators.atrWilder(candles15m, 14)
            ?: TechnicalIndicators.atrWilder(candles1h, 14)

        val vwapDistAtr = if (vwapPrice != null && atrValue != null && atrValue > 0.0) {
            (currentPrice - vwapPrice) / atrValue
        } else null
        val ema20DistAtr = if (ema20Price != null && atrValue != null && atrValue > 0.0) {
            (currentPrice - ema20Price) / atrValue
        } else null

        return MoveStructureAnalysis(
            move24hPct = seed.priceChangePercent24h,
            last1hChangePct = last1hChangePct,
            last1hMoveSharePct = last1hSharePct,
            shapeType = shapeType,
            distanceFromHigh24hPct = distFromHigh,
            distanceFromLow24hPct = distFromLow,
            vwapDistanceAtr = vwapDistAtr,
            ema20DistanceAtr = ema20DistAtr,
            vwapPrice = vwapPrice,
            ema20Price = ema20Price
        )
    }

    fun analyzeTimeframe(
        timeframe: String,
        candles: List<KlineCandle>,
        referencePrice: Double
    ): TimeframeAnalysis {
        val sorted = candles.sortedBy { it.openTimeMs }
        val lastClose = sorted.lastOrNull()?.close ?: referencePrice
        val ema20 = TechnicalIndicators.latestEma(sorted, 20)
        val ema50 = TechnicalIndicators.latestEma(sorted, 50)
        val rsi14 = TechnicalIndicators.rsiWilder(sorted, 14)
        val adx14 = TechnicalIndicators.adxWilder(sorted, 14)
        val atrPct = TechnicalIndicators.atrPercentWilder(sorted, 14)
        val divergence = TechnicalIndicators.detectRsiVolumeDivergence(sorted)
        val (supports, resistances) = TechnicalIndicators.extractPivotLevels(sorted, referencePrice)

        val trend = when {
            ema20 == null -> TimeframeTrend.SIDEWAYS
            adx14 != null && adx14 < 15.0 -> TimeframeTrend.SIDEWAYS
            lastClose > ema20 * 1.0015 && (ema50 == null || ema20 >= ema50 * 0.997) -> TimeframeTrend.UP
            lastClose < ema20 * 0.9985 && (ema50 == null || ema20 <= ema50 * 1.003) -> TimeframeTrend.DOWN
            else -> TimeframeTrend.SIDEWAYS
        }

        return TimeframeAnalysis(
            timeframe = timeframe,
            trend = trend,
            rsi14 = rsi14,
            adx14 = adx14,
            atrPct = atrPct,
            ema20 = ema20,
            divergence = divergence,
            supportLevels = supports,
            resistanceLevels = resistances
        )
    }

    /**
     * Evaluates self-history on up to 400 daily candles with ZERO look-ahead leakage:
     * - Excludes any unclosed current day (closeTimeMs > nowMs)
     * - For each closed day t in [0, closed.size - 2]: decides eligibility solely from day t
     *   (and day t-1 close), then observes day t+1 return strictly after day t closed.
     */
    fun computeHistoricalFollowThrough(
        dailyCandles: List<KlineCandle>,
        minMovePct: Double,
        nowMs: Long = System.currentTimeMillis()
    ): HistoricalFollowThroughStats {
        val closed = dailyCandles
            .filter { it.closeTimeMs <= nowMs && it.close > 0.0 }
            .sortedBy { it.openTimeMs }

        if (closed.size < 3) {
            return HistoricalFollowThroughStats(
                thresholdPct = minMovePct,
                evaluatedDaysCount = closed.size,
                sampleCount = 0,
                continuationCount = 0,
                reversalCount = 0,
                continuationPct = 0.0,
                reversalPct = 0.0,
                medianNextDayMovePct = 0.0,
                minNextDayMovePct = 0.0,
                maxNextDayMovePct = 0.0,
                lowSampleWarning = true
            )
        }

        var continuationCount = 0
        var reversalCount = 0
        val directionalNextDayReturns = mutableListOf<Double>()

        for (t in 0 until closed.size - 1) {
            val basePrice = if (t > 0) closed[t - 1].close else closed[t].open
            if (basePrice <= 0.0) continue

            val dayReturnPct = ((closed[t].close - basePrice) / basePrice) * 100.0
            if (abs(dayReturnPct) < minMovePct) continue

            // Observe next closed day t+1 ONLY after day t closed
            val nextDayClose = closed[t + 1].close
            val nextReturnPct = ((nextDayClose - closed[t].close) / closed[t].close) * 100.0
            val sameDir = (dayReturnPct > 0.0 && nextReturnPct > 0.0) ||
                (dayReturnPct < 0.0 && nextReturnPct < 0.0)

            if (sameDir) continuationCount++ else reversalCount++
            val signedInMoveDir = if (dayReturnPct >= 0.0) nextReturnPct else -nextReturnPct
            directionalNextDayReturns.add(signedInMoveDir)
        }

        val sampleCount = continuationCount + reversalCount
        val continuationPct = if (sampleCount > 0) (continuationCount.toDouble() / sampleCount) * 100.0 else 0.0
        val reversalPct = if (sampleCount > 0) (reversalCount.toDouble() / sampleCount) * 100.0 else 0.0
        val sortedNext = directionalNextDayReturns.sorted()
        val medianNext = if (sortedNext.isEmpty()) 0.0 else {
            val mid = sortedNext.size / 2
            if (sortedNext.size % 2 == 1) sortedNext[mid] else (sortedNext[mid - 1] + sortedNext[mid]) / 2.0
        }

        return HistoricalFollowThroughStats(
            thresholdPct = minMovePct,
            evaluatedDaysCount = closed.size,
            sampleCount = sampleCount,
            continuationCount = continuationCount,
            reversalCount = reversalCount,
            continuationPct = continuationPct,
            reversalPct = reversalPct,
            medianNextDayMovePct = medianNext,
            minNextDayMovePct = sortedNext.firstOrNull() ?: 0.0,
            maxNextDayMovePct = sortedNext.lastOrNull() ?: 0.0,
            lowSampleWarning = sampleCount < 8
        )
    }

    data class OrderBookMetrics(
        val spreadPercent: Double,
        val bidDepth05PctUsdt: Double,
        val askDepth05PctUsdt: Double,
        val totalDepth05PctUsdt: Double,
        val orderBookImbalancePct: Double = 0.0
    )

    fun computeOrderBookMetrics(
        depth: BinanceDepthDto?,
        referencePrice: Double
    ): OrderBookMetrics {
        if (depth == null || depth.bids.isEmpty() || depth.asks.isEmpty() || referencePrice <= 0.0) {
            return OrderBookMetrics(
                spreadPercent = 0.05,
                bidDepth05PctUsdt = 0.0,
                askDepth05PctUsdt = 0.0,
                totalDepth05PctUsdt = 0.0,
                orderBookImbalancePct = 0.0
            )
        }
        val bestBid = depth.bids.firstOrNull()?.getOrNull(0)?.toDoubleOrNull() ?: 0.0
        val bestAsk = depth.asks.firstOrNull()?.getOrNull(0)?.toDoubleOrNull() ?: 0.0
        val spreadPct = if (bestBid > 0.0 && bestAsk >= bestBid) {
            ((bestAsk - bestBid) / bestAsk) * 100.0
        } else 0.05

        val lowBound = referencePrice * 0.995
        val highBound = referencePrice * 1.005

        var bidDepth = 0.0
        for (level in depth.bids) {
            val px = level.getOrNull(0)?.toDoubleOrNull() ?: continue
            val qty = level.getOrNull(1)?.toDoubleOrNull() ?: continue
            if (px >= lowBound) bidDepth += px * qty
        }
        var askDepth = 0.0
        for (level in depth.asks) {
            val px = level.getOrNull(0)?.toDoubleOrNull() ?: continue
            val qty = level.getOrNull(1)?.toDoubleOrNull() ?: continue
            if (px <= highBound) askDepth += px * qty
        }

        val total = bidDepth + askDepth
        val imbPct = if (total > 0.0) ((bidDepth - askDepth) / total) * 100.0 else 0.0

        return OrderBookMetrics(
            spreadPercent = spreadPct,
            bidDepth05PctUsdt = bidDepth,
            askDepth05PctUsdt = askDepth,
            totalDepth05PctUsdt = total,
            orderBookImbalancePct = imbPct
        )
    }

    fun buildBtcRegimeSnapshot(
        candles1h: List<KlineCandle>,
        candles4h: List<KlineCandle>
    ): BtcRegimeSnapshot {
        val lastPrice = candles1h.lastOrNull()?.close ?: candles4h.lastOrNull()?.close ?: 0.0
        val tf1h = analyzeTimeframe("1h", candles1h, lastPrice)
        val tf4h = analyzeTimeframe("4h", candles4h, lastPrice)

        val summary = when {
            tf1h.trend == TimeframeTrend.UP && tf4h.trend == TimeframeTrend.UP ->
                "BTC صاعد على 1س و4س (مؤيد للـ LONG / يعارض SHORT)"
            tf1h.trend == TimeframeTrend.DOWN && tf4h.trend == TimeframeTrend.DOWN ->
                "BTC هابط على 1س و4س (مؤيد للـ SHORT / يعارض LONG)"
            tf1h.trend == TimeframeTrend.SIDEWAYS && tf4h.trend == TimeframeTrend.SIDEWAYS ->
                "BTC عرضي متوازن على 1س و4س"
            else ->
                "BTC متباين بين 1س (${tf1h.trend.labelAr}) و4س (${tf4h.trend.labelAr})"
        }

        return BtcRegimeSnapshot(
            trend1h = tf1h.trend,
            trend4h = tf4h.trend,
            atrPct1h = tf1h.atrPct,
            atrPct4h = tf4h.atrPct,
            adx1h = tf1h.adx14,
            summaryAr = summary
        )
    }

    fun summarizeSocialForCoin(
        symbol: String,
        posts24h: List<SocialPostEntity>,
        creators: Map<String, CreatorEntity>,
        suspicionThreshold: Int,
        coinBrief: CoinBrief? = null,
        nowMs: Long = System.currentTimeMillis()
    ): MoverSocialSummary {
        val window6hCutoff = nowMs - 6L * 60L * 60L * 1000L
        val window15mCutoff = nowMs - 15L * 60L * 1000L
        val window30mCutoff = nowMs - 30L * 60L * 1000L

        val cleanPosts24h = posts24h.filter { !it.isTrendingOnly && !it.isDuplicateOrSpam }
        val posts6h = cleanPosts24h.filter { it.createdAtMs >= window6hCutoff }
        val prev18hCount = (cleanPosts24h.size - posts6h.size).coerceAtLeast(0)
        val avg6hPrev = prev18hCount / 3.0
        val accelerationPct = if (avg6hPrev >= 1.0) {
            (((posts6h.size - avg6hPrev) / avg6hPrev) * 100.0).roundToInt()
        } else if (posts6h.size >= 2) {
            100
        } else 0

        val posts15m = posts24h.filter { it.createdAtMs >= window15mCutoff }
        val prev15mCount = posts24h.count { it.createdAtMs in window30mCutoff until window15mCutoff }
        val coordReport = coordinationDetector.analyzeCoin(
            symbol = symbol,
            postsInWindow15m = posts15m,
            postsPrev15mCount = prev15mCount,
            tick = null,
            creators = creators,
            suspicionThreshold = suspicionThreshold
        )

        val uniqueAuthors = cleanPosts24h.map { it.authorHandle }.distinct().size
        val directional = cleanPosts24h.filter { it.sentiment == "BULLISH" || it.sentiment == "BEARISH" }

        if (directional.size < 2) {
            return MoverSocialSummary(
                posts6h = posts6h.size,
                posts24h = cleanPosts24h.size,
                uniqueAuthors = uniqueAuthors,
                accelerationPct = accelerationPct,
                weightedSentiment = SentimentDirection.NEUTRAL,
                suspicionScore = coordReport.suspicionScore,
                suspicionReasons = coordReport.reasons,
                hasSufficientData = false,
                statusLabelAr = "لا بيانات اجتماعية كافية",
                coinBrief = coinBrief
            )
        }

        var bullWeight = 0.0
        var bearWeight = 0.0
        for (p in directional) {
            val weight = (creators[p.authorHandle]?.bayesianWeight ?: p.initialTrustWeight).coerceAtLeast(0.15)
            if (p.sentiment == "BULLISH") bullWeight += weight else bearWeight += weight
        }
        val totalW = (bullWeight + bearWeight).coerceAtLeast(0.01)
        val bullShare = bullWeight / totalW
        val weightedDir = when {
            bullShare >= 0.62 -> SentimentDirection.BULLISH
            bullShare <= 0.38 -> SentimentDirection.BEARISH
            else -> SentimentDirection.CONFLICTED
        }

        return MoverSocialSummary(
            posts6h = posts6h.size,
            posts24h = cleanPosts24h.size,
            uniqueAuthors = uniqueAuthors,
            accelerationPct = accelerationPct,
            weightedSentiment = weightedDir,
            suspicionScore = coordReport.suspicionScore,
            suspicionReasons = coordReport.reasons,
            hasSufficientData = true,
            statusLabelAr = weightedDir.labelAr,
            coinBrief = coinBrief
        )
    }

    /**
     * Full classification, rejection checking, and Limit-pullback trade setup generation.
     * Technical + Order-Flow dictates direction FIRST; social sentiment only modifies quality score.
     */
    fun evaluateAndBuildDetail(
        seed: MoverCandidateSeed,
        moveStructure: MoveStructureAnalysis,
        timeframes: List<TimeframeAnalysis>,
        dailyHistory: HistoricalFollowThroughStats,
        liquidityFlow: LiquidityOrderFlowSnapshot,
        btcRegime: BtcRegimeSnapshot,
        socialSummary: MoverSocialSummary,
        settings: RiskSettings,
        allowPullbackLimit: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        calibrationProfile: CalibrationProfileSummary = CalibrationProfileSummary(),
        onlineNeuralProfile: SentinelMiniBrain.OnlineWeightProfile? = null,
        candlesForQuantileAndBacktest: List<KlineCandle> = emptyList()
    ): MoverAnalysisDetail {
        val tfMap = timeframes.associateBy { it.timeframe }
        val tf5m = tfMap["5m"]
        val tf15m = tfMap["15m"]
        val tf1h = tfMap["1h"]
        val tf4h = tfMap["4h"]

        // 1) Technical + Order-Flow Classification (Social does NOT override direction)
        var contScore = 0
        var exhScore = 0
        val classReasons = mutableListOf<String>()

        val primaryTrend = tf15m?.trend ?: tf1h?.trend ?: TimeframeTrend.SIDEWAYS
        val higherTrend = tf1h?.trend ?: tf4h?.trend ?: TimeframeTrend.SIDEWAYS
        val expectedDirTrend = if (seed.isGainer) TimeframeTrend.UP else TimeframeTrend.DOWN
        val oppositeDirTrend = if (seed.isGainer) TimeframeTrend.DOWN else TimeframeTrend.UP

        if (primaryTrend == expectedDirTrend) {
            contScore += 2
            classReasons.add("اتجاه 15د متوافق مع الحركة (${primaryTrend.labelAr})")
        } else if (primaryTrend == oppositeDirTrend) {
            exhScore += 2
            classReasons.add("اتجاه 15د بدأ بالانعكاس ضد الحركة")
        }

        if (higherTrend == expectedDirTrend) {
            contScore += 2
        } else if (higherTrend == oppositeDirTrend) {
            exhScore += 1
        }

        if (moveStructure.shapeType == MoveShapeType.STEPWISE) {
            contScore += 2
            classReasons.add("بنية الحركة درجية متدرجة وليست قفزة معزولة")
        } else {
            exhScore += 2
            classReasons.add("معظم الحركة جاء في قفزة سريعة (${moveStructure.last1hMoveSharePct.roundToInt()}% آخر ساعة)")
        }

        val takerBuy = liquidityFlow.takerBuyRatioPct
        if (takerBuy != null) {
            if (seed.isGainer && takerBuy >= 52.0) {
                contScore += 2
                classReasons.add("تدفق Taker Buy قوي (${formatNum(takerBuy)}%) يدعم الاستمرار")
            } else if (seed.isGainer && takerBuy < 47.0) {
                exhScore += 2
                classReasons.add("تراجع Taker Buy (${formatNum(takerBuy)}%) رغم الصعود يشير لتصريف")
            } else if (!seed.isGainer && takerBuy <= 48.0) {
                contScore += 2
                classReasons.add("ضغط بيع Taker مستمر (شراء ${formatNum(takerBuy)}% فقط)")
            } else if (!seed.isGainer && takerBuy > 53.0) {
                exhScore += 2
                classReasons.add("امتصاص شرائي Taker Buy (${formatNum(takerBuy)}%) بعد الهبوط")
            }
        }

        val rsi15 = tf15m?.rsi14
        if (rsi15 != null) {
            if (seed.isGainer && rsi15 > 78.0) {
                exhScore += 2
                classReasons.add("تشبع شرائي حاد RSI(15m) = ${formatNum(rsi15)}")
            } else if (!seed.isGainer && rsi15 < 22.0) {
                exhScore += 2
                classReasons.add("تشبع بيعي حاد RSI(15m) = ${formatNum(rsi15)}")
            } else if ((seed.isGainer && rsi15 in 48.0..72.0) || (!seed.isGainer && rsi15 in 28.0..52.0)) {
                contScore += 1
            }
        }

        val div15 = tf15m?.divergence ?: DivergenceType.NONE
        val div1h = tf1h?.divergence ?: DivergenceType.NONE
        if (seed.isGainer && (div15 == DivergenceType.BEARISH_DIVERGENCE || div1h == DivergenceType.BEARISH_DIVERGENCE || div15 == DivergenceType.LOW_VOLUME_EXHAUSTION)) {
            exhScore += 2
            classReasons.add("رصد ${div15.labelAr}")
        } else if (!seed.isGainer && (div15 == DivergenceType.BULLISH_DIVERGENCE || div1h == DivergenceType.BULLISH_DIVERGENCE || div15 == DivergenceType.LOW_VOLUME_EXHAUSTION)) {
            exhScore += 2
            classReasons.add("رصد ${div15.labelAr}")
        }

        val oiDelta = liquidityFlow.oiChange15mPct
        if (oiDelta != null && oiDelta >= settings.oiChangeThresholdPct) {
            contScore += 1
            classReasons.add("توسع العقود المفتوحة OI (+${formatNum(oiDelta)}%)")
        }

        val funding = liquidityFlow.fundingRatePct
        if (funding != null && seed.isGainer && funding > settings.highFundingThresholdPct) {
            exhScore += 1
        } else if (funding != null && !seed.isGainer && funding < -settings.highFundingThresholdPct) {
            exhScore += 1
        }

        // Microstructure confluence: OrderBook Imbalance, Whale Top-20% Bias, Cross-Exchange
        val imb = liquidityFlow.orderBookImbalancePct
        if (imb != null) {
            if (seed.isGainer && imb >= 15.0) {
                contScore += 1
                classReasons.add("دفتر الأوامر مائل للطلب (+${formatNum(imb)}%)")
            } else if (seed.isGainer && imb <= -18.0) {
                exhScore += 1
                classReasons.add("مقاومة بيعية في دفتر الأوامر (${formatNum(imb)}%)")
            } else if (!seed.isGainer && imb <= -15.0) {
                contScore += 1
                classReasons.add("ضغط عرض في دفتر الأوامر (${formatNum(imb)}%)")
            } else if (!seed.isGainer && imb >= 18.0) {
                exhScore += 1
                classReasons.add("جدار شراء امتصاصي في دفتر الأوامر (+${formatNum(imb)}%)")
            }
        }
        val topLong = liquidityFlow.topTraderLongPct
        if (topLong != null) {
            if (seed.isGainer && topLong >= 60.0) contScore += 1
            else if (!seed.isGainer && topLong <= 40.0) contScore += 1
        }
        val crossScore = liquidityFlow.crossExchangeScore
        if (crossScore != null) {
            if ((seed.isGainer && crossScore >= 25) || (!seed.isGainer && crossScore <= -25)) {
                contScore += 1
                classReasons.add("تأكيد متزامن من المنصات العالمية (${if (crossScore >= 0) "+" else ""}$crossScore)")
            }
        }
        val spotDiv = liquidityFlow.spotPerpDivergenceAr
        if (!spotDiv.isNullOrBlank()) {
            classReasons.add(spotDiv)
            if (seed.isGainer && (liquidityFlow.spotCvdUsdt ?: 0.0) < 0.0 && (liquidityFlow.cvdUsdt ?: 0.0) > 0.0) {
                exhScore += 1
            } else if (!seed.isGainer && (liquidityFlow.spotCvdUsdt ?: 0.0) > 0.0 && (liquidityFlow.cvdUsdt ?: 0.0) < 0.0) {
                exhScore += 1
            }
        }
        if (liquidityFlow.spoofingDetected) {
            classReasons.add(liquidityFlow.spoofingWarningAr ?: "تحذير: احتمال Spoofing في دفتر الأوامر")
        }

        val classification = when {
            contScore >= 4 && contScore >= exhScore + 2 -> MoverClassification.CONTINUATION
            exhScore >= 4 && exhScore >= contScore + 2 -> MoverClassification.EXHAUSTION
            else -> MoverClassification.UNCLEAR
        }

        val setupSide: SignalSide? = when (classification) {
            MoverClassification.CONTINUATION -> if (seed.isGainer) SignalSide.LONG else SignalSide.SHORT
            MoverClassification.EXHAUSTION -> if (seed.isGainer) SignalSide.SHORT else SignalSide.LONG
            MoverClassification.UNCLEAR -> null
        }

        // Social confidence adjustment ONLY (never changes setupSide)
        var socialBonus = 0
        if (socialSummary.hasSufficientData && setupSide != null) {
            val agrees = (setupSide == SignalSide.LONG && socialSummary.weightedSentiment == SentimentDirection.BULLISH) ||
                (setupSide == SignalSide.SHORT && socialSummary.weightedSentiment == SentimentDirection.BEARISH)
            val opposes = (setupSide == SignalSide.LONG && socialSummary.weightedSentiment == SentimentDirection.BEARISH) ||
                (setupSide == SignalSide.SHORT && socialSummary.weightedSentiment == SentimentDirection.BULLISH)
            if (agrees) socialBonus += 6
            if (opposes) socialBonus -= 8
        }

        val horizon = settings.tradeHorizon
        val stopTf = when (horizon) {
            TradeHorizon.SCALP -> tf5m ?: tf15m
            TradeHorizon.INTRADAY -> tf1h ?: tf15m
            TradeHorizon.SHORT_SWING -> tf4h ?: tf1h
        }
        val levTf = when (horizon) {
            TradeHorizon.SCALP -> tf15m ?: tf5m
            TradeHorizon.INTRADAY -> tf1h ?: tf15m
            TradeHorizon.SHORT_SWING -> tf4h ?: tf1h
        }
        val stopAtrPct = stopTf?.atrPct ?: tf15m?.atrPct ?: tf1h?.atrPct
        val levAtrPct = levTf?.atrPct ?: stopAtrPct

        val vwapDistAtr = moveStructure.vwapDistanceAtr ?: 0.0
        val absVwapAtr = abs(vwapDistAtr)

        // Check mandatory rejection gates early
        val btcStrongDown = btcRegime.trend1h == TimeframeTrend.DOWN && btcRegime.trend4h == TimeframeTrend.DOWN
        val btcStrongUp = btcRegime.trend1h == TimeframeTrend.UP && btcRegime.trend4h == TimeframeTrend.UP
        val btcOpposes = (setupSide == SignalSide.LONG && btcStrongDown) ||
            (setupSide == SignalSide.SHORT && btcStrongUp)

        val poorLiquidity = liquidityFlow.spreadPercent > 0.25 ||
            liquidityFlow.quoteVolume24hUsdt < settings.moversMinVolumeUsdt ||
            (liquidityFlow.totalDepth05PctUsdt in 0.001..25_000.0)

        val highSuspicion = socialSummary.suspicionScore > settings.suspicionThreshold

        val isInstantOverextended = setupSide != null && (
            (setupSide == SignalSide.LONG && vwapDistAtr > 1.5) ||
                (setupSide == SignalSide.SHORT && vwapDistAtr < -1.5)
            )

        // Attempt to construct trade setup when technically directional
        var rejectionReason: String? = when {
            classification == MoverClassification.UNCLEAR || setupSide == null ->
                "التصنيف غير واضح فنياً (UNCLEAR): تعارض مؤشرات الاتجاه والتدفق"
            stopAtrPct == null || stopAtrPct <= 0.0 ->
                "بيانات ATR الحقيقية لإطار ${horizon.stopTimeframe} غير متوفرة"
            highSuspicion ->
                "رفض أمني: اشتباه حملة ترويجية منسقة (${socialSummary.suspicionScore}/100)"
            poorLiquidity ->
                "سيولة غير كافية أو فارق سعر مرتفع (Spread ${formatNum(liquidityFlow.spreadPercent)}%)"
            btcOpposes ->
                "رفض فلتر BTC: الاتجاه العام لـ BTC يعاكس ${setupSide.label} على 1س و4س"
            else -> null
        }

        var tradeSetup: MoverTradeSetup? = null
        if (rejectionReason == null && setupSide != null && stopAtrPct != null && stopAtrPct > 0.0) {
            val price = seed.lastPrice
            val atr15Pct = tf15m?.atrPct ?: stopAtrPct
            val atr15Abs = (price * (atr15Pct / 100.0)).coerceAtLeast(price * 0.002)
            val stopAtrAbs = price * (stopAtrPct / 100.0)

            // Entry anchor: Pullback Limit near EMA20 / VWAP / Pivot when overextended (>1.5 ATR from VWAP) or continuation pullback
            val candidatePullbacks = buildList {
                moveStructure.ema20Price?.let { add(it) }
                moveStructure.vwapPrice?.let { add(it) }
                if (setupSide == SignalSide.LONG) {
                    liquidityFlow.volumeProfileVal?.let { add(it) }
                    liquidityFlow.vwapLower15Sigma?.let { add(it) }
                    tf15m?.supportLevels?.forEach { add(it) }
                    tf1h?.supportLevels?.forEach { add(it) }
                } else {
                    liquidityFlow.volumeProfileVah?.let { add(it) }
                    liquidityFlow.vwapUpper15Sigma?.let { add(it) }
                    tf15m?.resistanceLevels?.forEach { add(it) }
                    tf1h?.resistanceLevels?.forEach { add(it) }
                }
            }.filter { lvl ->
                if (setupSide == SignalSide.LONG) {
                    lvl < price && (price - lvl) <= atr15Abs * 2.5
                } else {
                    lvl > price && (lvl - price) <= atr15Abs * 2.5
                }
            }

            if (isInstantOverextended && (!allowPullbackLimit || absVwapAtr > 3.5 || candidatePullbacks.isEmpty())) {
                rejectionReason = "البعد عن VWAP يتجاوز 1.5×ATR (${formatNum(absVwapAtr)}×ATR) دون منطقة ارتداد آمنة — ممنوع الدخول الفوري"
            } else {
                val isPullbackLimit = isInstantOverextended || candidatePullbacks.isNotEmpty()
                val limitPriceRaw = if (isPullbackLimit && candidatePullbacks.isNotEmpty()) {
                    if (setupSide == SignalSide.LONG) {
                        candidatePullbacks.maxOrNull() ?: (price - atr15Abs * 0.4)
                    } else {
                        candidatePullbacks.minOrNull() ?: (price + atr15Abs * 0.4)
                    }
                } else {
                    price
                }
                val limitPrice = roundPrice(limitPriceRaw, price)
                val zoneHalf = atr15Abs * 0.25
                val entryZoneLow = roundPrice(minOf(limitPrice, limitPrice - zoneHalf), price)
                val entryZoneHigh = roundPrice(maxOf(limitPrice, limitPrice + zoneHalf), price)

                // Structural SL behind nearest swing pivot, enforcing minimum horizon ATR stop distance
                val minStopDist = maxOf(stopAtrAbs * horizon.atrMultiplier, limitPrice * maxOf(liquidityFlow.spreadPercent * 3.0, 0.20) / 100.0)
                val maxAllowedStopDist = limitPrice * (settings.maxStopDistancePct.coerceAtLeast(1.5) / 100.0)

                val structuralPivotSl = if (setupSide == SignalSide.LONG) {
                    (tf15m?.supportLevels.orEmpty() + tf1h?.supportLevels.orEmpty())
                        .filter { it < limitPrice - minStopDist * 0.8 }
                        .maxOrNull()
                        ?.let { it - atr15Abs * 0.2 }
                } else {
                    (tf15m?.resistanceLevels.orEmpty() + tf1h?.resistanceLevels.orEmpty())
                        .filter { it > limitPrice + minStopDist * 0.8 }
                        .minOrNull()
                        ?.let { it + atr15Abs * 0.2 }
                }

                val rawStopDist = if (structuralPivotSl != null) {
                    abs(limitPrice - structuralPivotSl).coerceIn(minStopDist, maxAllowedStopDist)
                } else {
                    minStopDist
                }
                val stopDistPct = (rawStopDist / limitPrice) * 100.0

                val stopLoss = roundPrice(
                    if (setupSide == SignalSide.LONG) limitPrice - rawStopDist else limitPrice + rawStopDist,
                    price
                )

                // Safe leverage + 3x liquidation rule + BTC Beta(>1.8) protection
                val binanceTierCap = when {
                    liquidityFlow.quoteVolume24hUsdt >= 500_000_000.0 -> 20
                    liquidityFlow.quoteVolume24hUsdt >= 100_000_000.0 -> 10
                    else -> 5
                }
                val effCap = minOf(settings.maxLeverageCap, binanceTierCap).coerceAtLeast(1)
                val volLev = when {
                    levAtrPct == null || levAtrPct <= 0.0 -> 1
                    levAtrPct <= 1.5 -> 5
                    levAtrPct <= 2.6 -> 3
                    levAtrPct <= 4.0 -> 2
                    else -> 1
                }
                var lev = volLev.coerceIn(1, effCap)
                if ((liquidityFlow.btcBeta60 ?: 0.0) > 1.8 && btcRegime.trend1h == TimeframeTrend.DOWN && lev > 1) {
                    lev -= 1
                }
                var liqDistPct = riskEngine.estimateLiquidationDistancePct(lev)
                while (lev > 1 && liqDistPct < stopDistPct * 3.0) {
                    lev--
                    liqDistPct = riskEngine.estimateLiquidationDistancePct(lev)
                }

                if (stopDistPct > settings.maxStopDistancePct + 0.01) {
                    rejectionReason = "مسافة الوقف الهيكلي (${formatNum(stopDistPct)}%) تتجاوز الحد الأقصى (${formatNum(settings.maxStopDistancePct)}%)"
                } else if (liqDistPct < stopDistPct * 3.0) {
                    rejectionReason = "مسافة التصفية (${formatNum(liqDistPct)}%) أقل من 3× مسافة الوقف (${formatNum(stopDistPct * 3.0)}%)"
                } else {
                    // Up to 2 structural targets achievable inside horizon
                    val hourlyAtrAbs = price * ((tf1h?.atrPct ?: (stopAtrPct * 1.1)) / 100.0)
                    val maxReachableMove = hourlyAtrAbs * sqrt(horizon.expiryHours.toDouble()) * 1.45

                    val minTp1Dist = rawStopDist * settings.minRiskReward
                    val structuralTargets = if (setupSide == SignalSide.LONG) {
                        (tf15m?.resistanceLevels.orEmpty() + tf1h?.resistanceLevels.orEmpty())
                            .filter { it >= limitPrice + minTp1Dist * 0.92 && it <= limitPrice + maxReachableMove }
                            .sorted()
                    } else {
                        (tf15m?.supportLevels.orEmpty() + tf1h?.supportLevels.orEmpty())
                            .filter { it <= limitPrice - minTp1Dist * 0.92 && it >= limitPrice - maxReachableMove }
                            .sortedDescending()
                    }

                    val tp1DistRaw = structuralTargets.firstOrNull()?.let { abs(it - limitPrice) }
                        ?: (rawStopDist * maxOf(settings.minRiskReward + 0.35, 1.9))
                    val tp1Dist = minOf(tp1DistRaw, maxReachableMove)
                    val tp1Rr = tp1Dist / rawStopDist

                    if (tp1Rr < settings.minRiskReward) {
                        rejectionReason = "نسبة العائد للمخاطرة عند TP1 (${formatNum(tp1Rr)}x) أقل من الحد الأدنى (${settings.minRiskReward}x)"
                    } else {
                        val tp1 = roundPrice(
                            if (setupSide == SignalSide.LONG) limitPrice + tp1Dist else limitPrice - tp1Dist,
                            price
                        )
                        val tp2Candidate = structuralTargets.getOrNull(1)?.let { abs(it - limitPrice) }
                            ?: minOf(rawStopDist * 3.1, maxReachableMove)
                        val tp2 = if (tp2Candidate >= tp1Dist * 1.25 && tp2Candidate <= maxReachableMove * 1.1) {
                            roundPrice(
                                if (setupSide == SignalSide.LONG) limitPrice + tp2Candidate else limitPrice - tp2Candidate,
                                price
                            )
                        } else null
                        val tp2Rr = tp2?.let { abs(it - limitPrice) / rawStopDist }

                        val invalidationPx = roundPrice(
                            if (setupSide == SignalSide.LONG) {
                                if (isPullbackLimit) tp1 else stopLoss
                            } else {
                                if (isPullbackLimit) tp1 else stopLoss
                            },
                            price
                        )
                        val invalidationText = if (isPullbackLimit) {
                            "الصفقة لا تُفعَّل إن بلغ السعر ${formatNumPrice(invalidationPx)} قبل الدخول (أو كسر الوقف ${formatNumPrice(stopLoss)})"
                        } else {
                            "الصفقة لا تُفعَّل إن بلغ السعر ${formatNumPrice(stopLoss)} قبل الدخول"
                        }

                        val tp1Eta = estimateEtaRange(tp1Dist, hourlyAtrAbs, horizon, dailyHistory)
                        val tp2Eta = tp2?.let { estimateEtaRange(abs(it - limitPrice), hourlyAtrAbs, horizon, dailyHistory) }

                        val rawHistProb = if (dailyHistory.sampleCount >= 4) {
                            val baseHist = if (classification == MoverClassification.CONTINUATION) {
                                dailyHistory.continuationPct
                            } else {
                                dailyHistory.reversalPct
                            }
                            ((baseHist * 0.65) + 20.0 + socialBonus).roundToInt().coerceIn(32, 74)
                        } else {
                            (48 + contScore.coerceAtMost(8) + socialBonus).coerceIn(35, 68)
                        }

                        val neuralPred = if (settings.onDeviceNeuralAiEnabled) {
                            miniBrain.predict(
                                features = miniBrain.buildFeaturesFromMover(
                                    side = setupSide,
                                    moveStructure = moveStructure,
                                    timeframes = timeframes,
                                    liquidityFlow = liquidityFlow,
                                    btcRegime = btcRegime,
                                    suspicionScore = socialSummary.suspicionScore,
                                    socialAccelPct = socialSummary.accelerationPct,
                                    symbol = seed.symbol
                                ),
                                side = setupSide,
                                tier = if (contScore >= 6) "A" else "B",
                                setupType = classification.name,
                                calibrationProfile = calibrationProfile,
                                calibrationEngine = calibrationEngine,
                                onlineProfile = onlineNeuralProfile,
                                nowMs = nowMs
                            )
                        } else null

                        val quantileForecast = if (candlesForQuantileAndBacktest.size >= 16) {
                            QuantileForecaster.forecast2h(
                                candles = candlesForQuantileAndBacktest,
                                currentPrice = seed.lastPrice,
                                side = setupSide,
                                proposedStopLoss = stopLoss,
                                barMinutes = 5
                            )
                        } else null

                        val displayProb = if (neuralPred != null) {
                            ((rawHistProb * 0.35) + (neuralPred.calibratedWinProbPct * 0.65)).roundToInt().coerceIn(28, 84)
                        } else rawHistProb
                        val badgeLabel = neuralPred?.calibrationLabelAr ?: "غير معايَر"

                        val strengths = buildStrengths(
                            classification = classification,
                            moveStructure = moveStructure,
                            liquidityFlow = liquidityFlow,
                            btcRegime = btcRegime,
                            dailyHistory = dailyHistory,
                            tp1Rr = tp1Rr
                        )
                        val concerns = buildConcerns(
                            moveStructure = moveStructure,
                            dailyHistory = dailyHistory,
                            socialSummary = socialSummary,
                            liquidityFlow = liquidityFlow,
                            lev = lev,
                            btcRegime = btcRegime,
                            setupSide = setupSide,
                            symbol = seed.symbol
                        )

                        tradeSetup = MoverTradeSetup(
                            side = setupSide,
                            isLimitPullbackOnly = isPullbackLimit,
                            entryZoneLow = entryZoneLow,
                            entryZoneHigh = entryZoneHigh,
                            suggestedLimitPrice = limitPrice,
                            invalidationPrice = invalidationPx,
                            invalidationConditionAr = invalidationText,
                            stopLoss = stopLoss,
                            tp1 = tp1,
                            tp2 = tp2,
                            tp1RiskReward = tp1Rr,
                            tp2RiskReward = tp2Rr,
                            tp1EtaAr = tp1Eta,
                            tp2EtaAr = tp2Eta,
                            suggestedLeverage = lev,
                            liquidationDistancePct = liqDistPct,
                            uncalibratedWinProbPct = displayProb,
                            probabilityBadgeAr = badgeLabel,
                            strengths = strengths,
                            concerns = concerns,
                            neuralWinProbPct = neuralPred?.calibratedWinProbPct,
                            quantileForecast = quantileForecast
                        )
                    }
                }
            }
        }

        val finalStatus = if (rejectionReason == null && tradeSetup != null) MoverStatus.DONE else MoverStatus.REJECTED
        val domPenalty = if (setupSide == SignalSide.LONG && !seed.symbol.startsWith("BTC") && (btcRegime.btcDominancePct ?: 0.0) >= 57.5) 5 else 0
        val spoofPenalty = if (liquidityFlow.spoofingDetected) 10 else 0
        val qualityScore = if (finalStatus == MoverStatus.DONE) {
            val base = 58 + (contScore * 4) + (exhScore * 2) + socialBonus - domPenalty - spoofPenalty +
                ((tradeSetup!!.tp1RiskReward - 1.5) * 6.0).roundToInt()
            base.coerceIn(45, 96)
        } else {
            (25 + contScore + exhScore).coerceIn(10, 44)
        }

        val backtestSummary = if (candlesForQuantileAndBacktest.size >= 60) {
            SniperBacktestEngine.runWalkForward5m(candlesForQuantileAndBacktest, sideFilter = setupSide)
        } else null

        return MoverAnalysisDetail(
            symbol = seed.symbol,
            displayPair = seed.displayPair,
            lastPrice = seed.lastPrice,
            isGainer = seed.isGainer,
            status = finalStatus,
            classification = classification,
            classificationReasons = classReasons.ifEmpty { listOf("تحليل الأطر الزمنية المتعددة وبنية الحركة") },
            rejectionReason = rejectionReason,
            qualityScore = qualityScore,
            moveStructure = moveStructure,
            timeframes = timeframes,
            dailyHistory = dailyHistory,
            liquidityFlow = liquidityFlow,
            btcRegime = btcRegime,
            socialSummary = socialSummary,
            tradeSetup = tradeSetup,
            analyzedAtMs = nowMs,
            backtestSummary = backtestSummary
        )
    }

    private fun estimateEtaRange(
        distanceAbs: Double,
        hourlyAtrAbs: Double,
        horizon: TradeHorizon,
        history: HistoricalFollowThroughStats
    ): String {
        val hoursEst = if (hourlyAtrAbs > 0.0) {
            (distanceAbs / (hourlyAtrAbs * 0.72)).coerceIn(0.5, horizon.expiryHours.toDouble())
        } else 3.0
        val minH = max(0.5, (hoursEst * 0.65)).coerceAtMost(horizon.expiryHours * 0.85)
        val maxH = min(horizon.expiryHours.toDouble(), maxOf(minH + 0.5, hoursEst * 1.5))
        val histNote = if (history.sampleCount > 0) {
            " (وسيط يومي ${formatSigned(history.medianNextDayMovePct)}%)"
        } else ""
        return "${formatNum(minH)}–${formatNum(maxH)} ساعات$histNote"
    }

    private fun buildStrengths(
        classification: MoverClassification,
        moveStructure: MoveStructureAnalysis,
        liquidityFlow: LiquidityOrderFlowSnapshot,
        btcRegime: BtcRegimeSnapshot,
        dailyHistory: HistoricalFollowThroughStats,
        tp1Rr: Double
    ): List<String> {
        val list = mutableListOf<String>()
        list.add("${classification.labelAr} مدعوم ببنية ${moveStructure.shapeType.labelAr}")
        if (liquidityFlow.totalDepth05PctUsdt > 0.0) {
            list.add("عمق ±0.5% جيد (${formatVol(liquidityFlow.totalDepth05PctUsdt)}) وSpread ${formatNum(liquidityFlow.spreadPercent)}%")
        } else {
            list.add("حجم تداول قوي 24س (${formatVol(liquidityFlow.quoteVolume24hUsdt)})")
        }
        list.add("عائد/مخاطرة عند TP1 = ${formatNum(tp1Rr)}x ضمن أفق متوافق مع ${btcRegime.trend1h.labelAr} BTC")
        if (dailyHistory.sampleCount >= 8) {
            list[2] = "نسبة استمرار تاريخية ${formatNum(dailyHistory.continuationPct)}% (${dailyHistory.sampleCount} عينة) وعائد ${formatNum(tp1Rr)}x"
        }
        return list.take(3)
    }

    private fun buildConcerns(
        moveStructure: MoveStructureAnalysis,
        dailyHistory: HistoricalFollowThroughStats,
        socialSummary: MoverSocialSummary,
        liquidityFlow: LiquidityOrderFlowSnapshot,
        lev: Int,
        btcRegime: BtcRegimeSnapshot,
        setupSide: SignalSide,
        symbol: String
    ): List<String> {
        val list = mutableListOf<String>()
        if (moveStructure.shapeType == MoveShapeType.SINGLE_SPIKE) {
            list.add("قفزة حادة في الساعة الأخيرة (${moveStructure.last1hMoveSharePct.roundToInt()}%) تزيد احتمالية التذبذب")
        } else if (abs(moveStructure.vwapDistanceAtr ?: 0.0) > 1.5) {
            list.add("السعر مبتعد عن VWAP بـ ${formatNum(abs(moveStructure.vwapDistanceAtr ?: 0.0))}×ATR — يتطلب انتظار أمر Limit")
        } else {
            list.add("الحركة اليومية تجاوزت ${formatNum(abs(moveStructure.move24hPct))}% وقد تشهد جني أرباح سريع")
        }

        if (setupSide == SignalSide.LONG && !symbol.startsWith("BTC") && (btcRegime.btcDominancePct ?: 0.0) >= 57.5) {
            list.add("هيمنة BTC مرتفعة (${formatNum(btcRegime.btcDominancePct ?: 57.5)}%) قد تبطئ صعود البدائل")
        } else if (dailyHistory.lowSampleWarning) {
            list.add("عينة التاريخ اليومي صغيرة (${dailyHistory.sampleCount} أيام < 8) — موثوقية الإحصاء محدودة")
        } else {
            list.add("التباين التاريخي لليوم التالي يتراوح بين ${formatSigned(dailyHistory.minNextDayMovePct)}% و${formatSigned(dailyHistory.maxNextDayMovePct)}%")
        }

        if (!socialSummary.hasSufficientData) {
            list.add("لا توجد بيانات اجتماعية كافية حالياً للتحقق من الزخم الشعبي")
        } else if (socialSummary.suspicionScore >= 40) {
            list.add("درجة اشتباه تنسيق متوسطة (${socialSummary.suspicionScore}/100) تتطلب حذراً")
        } else if (liquidityFlow.fundingRatePct != null && abs(liquidityFlow.fundingRatePct) >= 0.03) {
            list.add("معدل التمويل (${formatSigned(liquidityFlow.fundingRatePct)}%) يرفع تكلفة الاحتفاظ برافعة ${lev}x")
        } else {
            list.add("مراعاة الانزلاق السعري عند تنفيذ أوامر الحد برافعة ${lev}x")
        }
        return list.take(3)
    }

    private fun roundPrice(price: Double, reference: Double): Double {
        val decimals = when {
            reference >= 1000.0 -> 2
            reference >= 10.0 -> 2
            reference >= 1.0 -> 4
            reference >= 0.01 -> 5
            else -> 7
        }
        val factor = Math.pow(10.0, decimals.toDouble())
        return round(price * factor) / factor
    }

    private fun formatNum(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun formatSigned(value: Double): String = String.format(Locale.US, "%+.1f", value)
    private fun formatNumPrice(value: Double): String = when {
        value >= 100.0 -> String.format(Locale.US, "%.2f", value)
        value >= 1.0 -> String.format(Locale.US, "%.4f", value)
        else -> String.format(Locale.US, "%.6f", value)
    }
    private fun formatVol(v: Double): String = when {
        v >= 1_000_000_000.0 -> String.format(Locale.US, "$%.2fB", v / 1_000_000_000.0)
        v >= 1_000_000.0 -> String.format(Locale.US, "$%.1fM", v / 1_000_000.0)
        v >= 1_000.0 -> String.format(Locale.US, "$%.0fK", v / 1_000.0)
        else -> String.format(Locale.US, "$%.0f", v)
    }
}
