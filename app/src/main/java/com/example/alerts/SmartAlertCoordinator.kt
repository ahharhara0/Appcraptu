package com.example.alerts

import android.content.Context
import android.content.SharedPreferences
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PaperTradeStatus
import com.example.data.local.TradeSignalEntity
import com.example.domain.model.AlertCategory
import com.example.domain.model.AlertDeliveryDecision
import com.example.domain.model.MomentumCandidate
import com.example.domain.model.PendingAlertEvent
import com.example.domain.model.RiskSettings
import com.example.domain.model.SignalStatus
import com.example.domain.model.SniperOpportunity
import java.util.Calendar
import java.util.Locale

interface AlertHistoryStore {
    fun getRecentSentTimestamps(sinceMs: Long): List<Long>
    fun getLastCoinAlertMs(symbol: String): Long?
    fun recordAlertDelivered(symbols: Collection<String>, timestampMs: Long)
    fun clearAll()
}

class InMemoryAlertHistoryStore : AlertHistoryStore {
    private val sentTimestamps = mutableListOf<Long>()
    private val lastCoinAlert = mutableMapOf<String, Long>()

    override fun getRecentSentTimestamps(sinceMs: Long): List<Long> {
        sentTimestamps.removeAll { it < sinceMs }
        return sentTimestamps.toList()
    }

    override fun getLastCoinAlertMs(symbol: String): Long? = lastCoinAlert[symbol.uppercase(Locale.US)]

    override fun recordAlertDelivered(symbols: Collection<String>, timestampMs: Long) {
        sentTimestamps.add(timestampMs)
        symbols.forEach { sym ->
            lastCoinAlert[sym.uppercase(Locale.US)] = timestampMs
        }
    }

    override fun clearAll() {
        sentTimestamps.clear()
        lastCoinAlert.clear()
    }
}

class SharedPrefsAlertHistoryStore(context: Context) : AlertHistoryStore {
    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences("sentinel_alert_history", Context.MODE_PRIVATE)

    @Synchronized
    override fun getRecentSentTimestamps(sinceMs: Long): List<Long> {
        val raw = prefs.getString(KEY_SENT_TIMESTAMPS, "").orEmpty()
        val parsed = raw.split(',')
            .mapNotNull { it.trim().toLongOrNull() }
            .filter { it >= sinceMs }
        prefs.edit().putString(KEY_SENT_TIMESTAMPS, parsed.joinToString(",")).apply()
        return parsed
    }

    @Synchronized
    override fun getLastCoinAlertMs(symbol: String): Long? {
        val v = prefs.getLong(KEY_COIN_PREFIX + symbol.uppercase(Locale.US), -1L)
        return if (v > 0L) v else null
    }

    @Synchronized
    override fun recordAlertDelivered(symbols: Collection<String>, timestampMs: Long) {
        val cutoff = timestampMs - SmartAlertCoordinator.ONE_HOUR_MS
        val existing = getRecentSentTimestamps(cutoff).toMutableList()
        existing.add(timestampMs)
        val editor = prefs.edit()
            .putString(KEY_SENT_TIMESTAMPS, existing.joinToString(","))
        symbols.forEach { sym ->
            editor.putLong(KEY_COIN_PREFIX + sym.uppercase(Locale.US), timestampMs)
        }
        editor.apply()
    }

    @Synchronized
    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_SENT_TIMESTAMPS = "sent_timestamps"
        private const val KEY_COIN_PREFIX = "coin_last_"
    }
}

/**
 * Pure smart-alert decision engine with:
 * - Independent per-channel enablement
 * - Watchlist prioritization
 * - Quiet hours (supporting overnight wrap-around e.g. 23 -> 07)
 * - 30-minute per-coin cooldown
 * - Hourly max alert cap
 * - Coalescing/merging similar alerts within the same AlertCategory
 */
class SmartAlertCoordinator(
    private val historyStore: AlertHistoryStore,
    private val localHourProvider: (Long) -> Int = { timestampMs ->
        Calendar.getInstance().apply { timeInMillis = timestampMs }.get(Calendar.HOUR_OF_DAY)
    }
) {

    fun isChannelEnabled(category: AlertCategory, settings: RiskSettings): Boolean = when (category) {
        AlertCategory.STRONG_OPPORTUNITY -> settings.channelStrongOpportunity
        AlertCategory.SUDDEN_MOMENTUM -> settings.channelSuddenMomentum
        AlertCategory.WATCHLIST_SUSPICION -> settings.channelWatchlistSuspicion
        AlertCategory.PAPER_TRADE_UPDATE -> settings.channelPaperTrade
        AlertCategory.MOVERS_SCAN_COMPLETE -> settings.channelMoversScan
        AlertCategory.LIMIT_ENTRY_FILLED -> settings.channelLimitFilled
        AlertCategory.LIQUIDITY_SWEEP_SNIPER -> settings.channelSniperRadar
    }

    fun isWithinQuietHours(nowMs: Long, settings: RiskSettings): Boolean {
        if (!settings.quietHoursEnabled) return false
        val start = settings.quietStartHour.coerceIn(0, 23)
        val end = settings.quietEndHour.coerceIn(0, 23)
        if (start == end) return false
        val currentHour = localHourProvider(nowMs).coerceIn(0, 23)
        return if (start < end) {
            currentHour in start until end
        } else {
            // Overnight range e.g. 23..7 -> 23, 0, 1, 2, 3, 4, 5, 6
            currentHour >= start || currentHour < end
        }
    }

    fun buildCandidateEvents(
        signals: List<TradeSignalEntity>,
        candidates: List<MomentumCandidate>,
        previousRanks: Map<String, Int>,
        settings: RiskSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<PendingAlertEvent> {
        val watchlist = settings.watchlistSymbols.map { it.uppercase(Locale.US) }.toSet()
        val events = mutableListOf<PendingAlertEvent>()

        // 1) Strong opportunity alerts: non-rejected signal >= confidence threshold
        signals.filter { sig ->
            sig.status != SignalStatus.REJECTED_RISK.name &&
                sig.confidenceScore >= settings.strongOpportunityMinConfidence
        }.forEach { sig ->
            val symUpper = sig.symbol.uppercase(Locale.US)
            val isWatch = symUpper in watchlist
            events += PendingAlertEvent(
                category = AlertCategory.STRONG_OPPORTUNITY,
                symbol = symUpper,
                displayPair = sig.displayPair,
                titleAr = "فرصة قوية: ${sig.displayPair} (${sig.side})",
                bodyAr = "ثقة ${sig.confidenceScore}% | دخول ${formatCompact(sig.entryPrice)} | رافعة ${sig.suggestedLeverage}x",
                isWatchlist = isWatch,
                priorityScore = sig.confidenceScore + if (isWatch) 20 else 0,
                createdAtMs = nowMs
            )
        }

        // 2) Sudden momentum jump with market confirmation
        candidates.forEachIndexed { idx, candidate ->
            val currentRank = idx + 1
            val prevRank = previousRanks[candidate.symbol.uppercase(Locale.US)]
            val jumpedRank = prevRank == null || (prevRank - currentRank) >= 2
            val confScore = candidate.futuresConfirmation?.score ?: 0
            val marketConfirmed = confScore >= 15 || candidate.marketConfirmation >= 0.62
            if (jumpedRank && marketConfirmed && candidate.momentumChangePct >= 40) {
                val symUpper = candidate.symbol.uppercase(Locale.US)
                val isWatch = symUpper in watchlist
                events += PendingAlertEvent(
                    category = AlertCategory.SUDDEN_MOMENTUM,
                    symbol = symUpper,
                    displayPair = candidate.displayPair,
                    titleAr = "زخم مفاجئ: ${candidate.displayPair}",
                    bodyAr = "قفزة زخم +${candidate.momentumChangePct}% (المرتبة #$currentRank) مع تأكيد سوقي (${confScore})",
                    isWatchlist = isWatch,
                    priorityScore = candidate.momentumChangePct + if (isWatch) 25 else 0,
                    createdAtMs = nowMs
                )
            }
        }

        // 3) Suspicious campaign on Watchlist coin
        candidates.forEach { candidate ->
            val symUpper = candidate.symbol.uppercase(Locale.US)
            val isWatch = symUpper in watchlist
            val coord = candidate.coordinationReport
            if (isWatch && coord != null && coord.suspicionScore > settings.suspicionThreshold) {
                events += PendingAlertEvent(
                    category = AlertCategory.WATCHLIST_SUSPICION,
                    symbol = symUpper,
                    displayPair = candidate.displayPair,
                    titleAr = "حملة مشبوهة على ${candidate.displayPair}",
                    bodyAr = "درجة الاشتباه ${coord.suspicionScore}/100: ${coord.reasons.firstOrNull() ?: "نشاط منسق مشبوه"}",
                    isWatchlist = true,
                    priorityScore = coord.suspicionScore + 30,
                    createdAtMs = nowMs
                )
            }
        }

        return events
    }

    fun buildPaperTradeEvent(
        trade: PaperTradeEntity,
        watchlistSymbols: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): PendingAlertEvent {
        val symUpper = trade.symbol.uppercase(Locale.US)
        val isWatch = symUpper in watchlistSymbols.map { it.uppercase(Locale.US) }
        val statusEnum = runCatching { PaperTradeStatus.valueOf(trade.status) }
            .getOrDefault(PaperTradeStatus.OPEN)
        val pnlStr = String.format(Locale.US, "%+.2f USDT", trade.realizedPnlUsdt)
        val body = when (statusEnum) {
            PaperTradeStatus.OPEN -> if (!trade.isFilled && trade.orderType == "LIMIT") {
                "أمر Limit بانتظار الدخول ${trade.side} عند ${formatCompact(trade.entryPrice)} (حجم ${formatCompact(trade.sizeUsdt)} USDT)"
            } else {
                "تم فتح صفقة ورقية ${trade.side} بحجم ${formatCompact(trade.sizeUsdt)} USDT عند ${formatCompact(trade.entryPrice)}"
            }
            PaperTradeStatus.HIT_TP -> "تحقق الهدف! الربح المتحقق $pnlStr (${String.format(Locale.US, "%+.2fR", trade.realizedRr)})"
            PaperTradeStatus.HIT_SL -> "ضرب وقف الخسارة! النتيجة $pnlStr (${String.format(Locale.US, "%+.2fR", trade.realizedRr)})"
            PaperTradeStatus.CLOSED_MANUAL -> "أُغلقت يدوياً عند ${formatCompact(trade.closePrice ?: trade.entryPrice)} | $pnlStr"
            PaperTradeStatus.EXPIRED -> "انتهت مدة الصفقة عند ${formatCompact(trade.closePrice ?: trade.entryPrice)} | $pnlStr"
            PaperTradeStatus.INVALIDATED -> "أُلغيت صفقة Limit قبل تفعيل الدخول (وصل السعر للهدف/الإلغاء مسبقاً)"
        }
        return PendingAlertEvent(
            category = AlertCategory.PAPER_TRADE_UPDATE,
            symbol = symUpper,
            displayPair = trade.displayPair,
            titleAr = "تحديث صفقة: ${trade.displayPair} (${statusEnum.labelAr})",
            bodyAr = body,
            isWatchlist = isWatch,
            priorityScore = if (isWatch) 95 else 80,
            createdAtMs = nowMs
        )
    }

    fun buildLimitFillEvent(
        trade: PaperTradeEntity,
        watchlistSymbols: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): PendingAlertEvent {
        val symUpper = trade.symbol.uppercase(Locale.US)
        val isWatch = symUpper in watchlistSymbols.map { it.uppercase(Locale.US) }
        return PendingAlertEvent(
            category = AlertCategory.LIMIT_ENTRY_FILLED,
            symbol = symUpper,
            displayPair = trade.displayPair,
            titleAr = "تفعّل أمر Limit: ${trade.displayPair} (${trade.side})",
            bodyAr = "لامس السعر منطقة الدخول ${formatCompact(trade.entryPrice)} • الهدف ${formatCompact(trade.tp)} • الوقف ${formatCompact(trade.sl)}",
            isWatchlist = isWatch,
            priorityScore = if (isWatch) 98 else 86,
            createdAtMs = nowMs
        )
    }

    fun buildSniperEvent(
        opportunity: SniperOpportunity,
        watchlistSymbols: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): PendingAlertEvent {
        val symUpper = opportunity.symbol.uppercase(Locale.US)
        val isWatch = symUpper in watchlistSymbols.map { it.uppercase(Locale.US) }
        return PendingAlertEvent(
            category = AlertCategory.LIQUIDITY_SWEEP_SNIPER,
            symbol = symUpper,
            displayPair = opportunity.displayPair,
            titleAr = "قناص الفرص: ${opportunity.displayPair} (${opportunity.side.label})",
            bodyAr = "${opportunity.patternType.labelAr} • دخول ${formatCompact(opportunity.entryLimitPrice)} • R:R ${String.format(Locale.US, "%.2f", opportunity.riskRewardRatio)}x",
            isWatchlist = isWatch,
            priorityScore = opportunity.confidenceScore + if (isWatch) 20 else 0,
            createdAtMs = nowMs
        )
    }

    fun evaluateAndDispatch(
        events: List<PendingAlertEvent>,
        settings: RiskSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<AlertDeliveryDecision> {
        if (events.isEmpty()) return emptyList()
        if (isWithinQuietHours(nowMs, settings)) return emptyList()

        val recentHourCount = historyStore.getRecentSentTimestamps(nowMs - ONE_HOUR_MS).size
        var remainingHourQuota = (settings.maxAlertsPerHour.coerceAtLeast(1) - recentHourCount)
            .coerceAtLeast(0)
        if (remainingHourQuota == 0) return emptyList()

        val eligible = events
            .filter { event ->
                isChannelEnabled(event.category, settings) &&
                    !isCoinInCooldown(event.symbol, nowMs)
            }
            .distinctBy { "${it.category.name}:${it.symbol.uppercase(Locale.US)}" }

        if (eligible.isEmpty()) return emptyList()

        // Group similar alerts by category and merge each group into 1 notification
        val grouped = eligible.groupBy { it.category }
        val prioritizedGroups = grouped.entries
            .map { (cat, list) ->
                val sortedList = list.sortedWith(
                    compareByDescending<PendingAlertEvent> { it.isWatchlist }
                        .thenByDescending { it.priorityScore }
                )
                cat to sortedList
            }
            .sortedWith(
                compareByDescending<Pair<AlertCategory, List<PendingAlertEvent>>> { (_, list) ->
                    list.any { it.isWatchlist }
                }.thenByDescending { (_, list) ->
                    list.maxOf { it.priorityScore }
                }
            )

        val decisions = mutableListOf<AlertDeliveryDecision>()
        for ((category, groupEvents) in prioritizedGroups) {
            if (remainingHourQuota <= 0) break

            val primary = groupEvents.first()
            val mergedSymbols = groupEvents.map { it.symbol.uppercase(Locale.US) }.distinct()
            val mergedPairs = groupEvents.map { it.displayPair }.distinct()
            val isWatchPriority = groupEvents.any { it.isWatchlist }

            val (title, body) = if (groupEvents.size == 1) {
                primary.titleAr to primary.bodyAr
            } else {
                val extraCount = mergedPairs.size - 1
                val watchTag = if (isWatchPriority) " ★" else ""
                val mergedTitle = "${category.labelAr}$watchTag: ${primary.displayPair} + $extraCount أخرى"
                val mergedBody = "${mergedPairs.joinToString(" • ")}\n${primary.bodyAr}"
                mergedTitle to mergedBody
            }

            historyStore.recordAlertDelivered(mergedSymbols, nowMs)
            remainingHourQuota--

            decisions += AlertDeliveryDecision(
                category = category,
                primarySymbol = primary.symbol.uppercase(Locale.US),
                mergedSymbols = mergedSymbols,
                title = title,
                body = body,
                isWatchlistPriority = isWatchPriority
            )
        }

        return decisions
    }

    private fun isCoinInCooldown(symbol: String, nowMs: Long): Boolean {
        val lastAt = historyStore.getLastCoinAlertMs(symbol.uppercase(Locale.US)) ?: return false
        return (nowMs - lastAt) < COIN_COOLDOWN_MS
    }

    private fun formatCompact(value: Double): String {
        return when {
            value >= 100.0 -> String.format(Locale.US, "%.2f", value)
            value >= 1.0 -> String.format(Locale.US, "%.4f", value)
            else -> String.format(Locale.US, "%.6f", value)
        }
    }

    companion object {
        const val COIN_COOLDOWN_MS = 30L * 60L * 1000L
        const val ONE_HOUR_MS = 60L * 60L * 1000L
    }
}
