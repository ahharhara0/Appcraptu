package com.example.engine

import com.example.data.local.CreatorEntity
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.data.remote.RawSquarePostInput
import com.example.domain.model.MarketTick
import java.util.Locale
import kotlin.math.round

object DemoSquareFeedGenerator {

    private fun fmt(value: Double): String {
        val decimals = if (value >= 10.0) 2 else 4
        val factor = Math.pow(10.0, decimals.toDouble())
        val rounded = round(value * factor) / factor
        return String.format(Locale.US, "%.${decimals}f", rounded)
    }

    fun generateDemoPosts(
        nowMs: Long = System.currentTimeMillis(),
        marketTicks: Map<String, MarketTick> = emptyMap()
    ): List<RawSquarePostInput> {
        val m = 60_000L
        val sol = marketTicks["SOLUSDT"]?.lastPrice ?: 142.5
        val eth = marketTicks["ETHUSDT"]?.lastPrice ?: 3250.0
        val xrp = marketTicks["XRPUSDT"]?.lastPrice ?: 0.62
        val doge = marketTicks["DOGEUSDT"]?.lastPrice ?: 0.16

        return listOf(
            // --- SOLUSDT: Strong recent 15m + 5m acceleration (Bullish) ---
            RawSquarePostInput("demo_sol_1", "@whale_pulse_ar", "نبض الحيتان", 48200, true,
                "سولانا \$SOL اختراق واضح لمقاومة 15m مع حجم تداول متزايد، دخول لونج من سعر ${fmt(sol)} هدف ${fmt(sol * 1.032)} وقف ${fmt(sol * 0.985)}", nowMs - 1 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_2", "@alpha_quant", "Alpha Quant", 31500, true,
                "\$SOL/USDT clean 15m breakout holding support. Bullish momentum accelerating, TP ${fmt(sol * 1.028)} SL ${fmt(sol * 0.986)}", nowMs - 2 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_3", "@nasser_crypto", "ناصر كريبتو", 14300, false,
                "تجميع قوي على SOLUSDT على فريم 15 دقيقة، الزخم الشرائي ممتاز وأهداف صعودية قريبة", nowMs - 3 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_4", "@sol_hunter", "SOL Hunter", 9200, false,
                "SOL bullish rally starting now, higher high confirmed on 5m and 15m!", nowMs - 4 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_5", "@tarek_charts", "طارق شارت", 22900, true,
                "سولانا تظهر ارتداد صعودي ممتاز بعد اختبار الدعم، فرصة شراء هدف ${fmt(sol * 1.04)} وقف ${fmt(sol * 0.982)}", nowMs - 7 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_6", "@macro_desk", "Macro Desk", 65000, true,
                "SOLUSDT spot CVD rising alongside Futures open interest, bullish continuation expected 1h", nowMs - 9 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_7", "@amina_trades", "أمينة تداول", 8400, false,
                "SOL long setup active, bounce from VWAP looks solid.", nowMs - 11 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_8", "@bear_watch", "Bear Watch", 5100, false,
                "Caution on SOL, approaching minor resistance, might see short-term rejection.", nowMs - 13 * m, "Demo Stream"),
            // Baseline 15-30m ago for SOL
            RawSquarePostInput("demo_sol_b1", "@alpha_quant", "Alpha Quant", 31500, true,
                "Watching \$SOL consolidation near range mid.", nowMs - 21 * m, "Demo Stream"),
            RawSquarePostInput("demo_sol_b2", "@nasser_crypto", "ناصر كريبتو", 14300, false,
                "سولانا تتحرك بشكل عرضي بانتظار السيولة.", nowMs - 26 * m, "Demo Stream"),

            // --- ETHUSDT: Strong Bullish momentum ---
            RawSquarePostInput("demo_eth_1", "@eth_beacon", "ETH Beacon", 52100, true,
                "\$ETH/USDT breakout above intraday range, bullish buyers stepping in aggressively 15m TP ${fmt(eth * 1.025)} SL ${fmt(eth * 0.988)}", nowMs - 2 * m, "Demo Stream"),
            RawSquarePostInput("demo_eth_2", "@fahad_futures", "فهد فيوتشرز", 27400, true,
                "إيثيريوم ETH صعود قوي مع تجاوز المقاومة، هدف ${fmt(eth * 1.03)} وقف ${fmt(eth * 0.985)} على فريم ساعة", nowMs - 4 * m, "Demo Stream"),
            RawSquarePostInput("demo_eth_3", "@defi_sniper", "DeFi Sniper", 19000, false,
                "ETHUSDT long momentum building cleanly, accumulate dips.", nowMs - 6 * m, "Demo Stream"),
            RawSquarePostInput("demo_eth_4", "@sara_fx_crypto", "سارة للتحليل", 12600, false,
                "ETH فرصة شراء واضحة مع استقرار البيتكوين وإيجابية التمويل.", nowMs - 10 * m, "Demo Stream"),
            RawSquarePostInput("demo_eth_5", "@grid_master", "Grid Master", 4300, false,
                "Ethereum golden cross forming on 15m chart, upside ahead.", nowMs - 12 * m, "Demo Stream"),
            RawSquarePostInput("demo_eth_b1", "@eth_beacon", "ETH Beacon", 52100, true,
                "ETH holding key support cleanly.", nowMs - 22 * m, "Demo Stream"),
            RawSquarePostInput("demo_eth_b2", "@fahad_futures", "فهد فيوتشرز", 27400, true,
                "نراقب إيثيريوم عند مناطق الدعم الحالية.", nowMs - 27 * m, "Demo Stream"),

            // --- XRPUSDT: Conflicted ---
            RawSquarePostInput("demo_xrp_1", "@ripple_news_ar", "أخبار ريبل", 34000, true,
                "ريبل \$XRP انطلاقة صعودية قوية وتجميع حيتان واضح الآن! هدف ${fmt(xrp * 1.035)} وقف ${fmt(xrp * 0.982)}", nowMs - 2 * m, "Demo Stream"),
            RawSquarePostInput("demo_xrp_2", "@short_king", "Short King", 29500, true,
                "\$XRP/USDT heavy rejection at resistance, short setup looks sharp, breakdown coming 15m TP ${fmt(xrp * 0.972)} SL ${fmt(xrp * 1.015)}", nowMs - 3 * m, "Demo Stream"),
            RawSquarePostInput("demo_xrp_3", "@khalid_scalp", "خالد سكالب", 11200, false,
                "XRP تشبع شرائي وضغط بيعي متزايد عند القمة، أتوقع تصحيح وهبوط قريب", nowMs - 6 * m, "Demo Stream"),
            RawSquarePostInput("demo_xrp_4", "@xrp_army_vip", "XRP Pulse", 18700, false,
                "XRPUSDT breakout imminent, long buyers absorbing every dip!", nowMs - 8 * m, "Demo Stream"),
            RawSquarePostInput("demo_xrp_5", "@bear_watch", "Bear Watch", 5100, false,
                "XRP bearish divergence on 15m RSI, taking short.", nowMs - 11 * m, "Demo Stream"),
            RawSquarePostInput("demo_xrp_b1", "@ripple_news_ar", "أخبار ريبل", 34000, true,
                "ريبل في نطاق عرضي ضيق.", nowMs - 24 * m, "Demo Stream"),

            // --- DOGEUSDT: Bearish + Coordinated Shill Spam Duplicates ---
            RawSquarePostInput("demo_doge_1", "@short_king", "Short King", 29500, true,
                "\$DOGE/USDT breakdown below 15m support, bearish momentum accelerating, short entry ${fmt(doge)} TP ${fmt(doge * 0.968)} SL ${fmt(doge * 1.018)}", nowMs - 1 * m, "Demo Stream"),
            RawSquarePostInput("demo_doge_2", "@omar_risk", "عمر للمخاطر", 16800, true,
                "دوجكوين DOGE كسر دعم مهم مع ضغط بيعي واضح، شورت هدف ${fmt(doge * 0.97)} وقف ${fmt(doge * 1.016)} 15m", nowMs - 4 * m, "Demo Stream"),
            RawSquarePostInput("demo_doge_3", "@meme_radar", "Meme Radar", 7900, false,
                "DOGEUSDT dump continues, sell pressure dominating order book.", nowMs - 8 * m, "Demo Stream"),
            RawSquarePostInput("demo_doge_spam1", "@bot_shill_01", "PumpBot 01", 210, false,
                "DOGEUSDT TO THE MOON 100X PUMP NOW BUY FAST JOIN GROUP #gem 🚀🔥", nowMs - 3 * m, "Demo Stream", authorAccountAgeDays = 6),
            RawSquarePostInput("demo_doge_spam2", "@bot_shill_02", "PumpBot 02", 180, false,
                "DOGEUSDT TO THE MOON 100X PUMP NOW BUY FAST JOIN GROUP! #gem 🚀🔥", nowMs - 3 * m + 12_000L, "Demo Stream", authorAccountAgeDays = 8),
            RawSquarePostInput("demo_doge_spam3", "@bot_shill_03", "PumpBot 03", 145, false,
                "DOGEUSDT TO THE MOON 100X PUMP NOW BUY FAST JOIN GROUP!! #100x 🚀💎", nowMs - 2 * m, "Demo Stream", authorAccountAgeDays = 5),
            RawSquarePostInput("demo_doge_b1", "@omar_risk", "عمر للمخاطر", 16800, true,
                "دوجكوين ضعيفة أمام المقاومة.", nowMs - 23 * m, "Demo Stream"),

            // --- BTCUSDT ---
            RawSquarePostInput("demo_btc_1", "@macro_desk", "Macro Desk", 65000, true,
                "\$BTC holding key 15m structure, bullish funding healthy, steady upside bias 4h", nowMs - 5 * m, "Demo Stream"),
            RawSquarePostInput("demo_btc_2", "@whale_pulse_ar", "نبض الحيتان", 48200, true,
                "بيتكوين BTC تجميع مؤسسي مستقر فوق الدعم الرئيسي 1h", nowMs - 9 * m, "Demo Stream"),
            RawSquarePostInput("demo_btc_b1", "@macro_desk", "Macro Desk", 65000, true,
                "BTC range steady.", nowMs - 25 * m, "Demo Stream")
        )
    }

    fun generateSeedCreators(nowMs: Long = System.currentTimeMillis()): List<CreatorEntity> = listOf(
        CreatorEntity("@macro_desk", "Macro Desk", 65000, true, 12, 9, 2, 0, 1, 1.45, 0.84, "BULLISH", 0, nowMs - 5 * 60_000L),
        CreatorEntity("@whale_pulse_ar", "نبض الحيتان", 48200, true, 12, 8, 3, 1, 0, 1.18, 0.81, "BULLISH", 0, nowMs - 1 * 60_000L),
        CreatorEntity("@alpha_quant", "Alpha Quant", 31500, true, 11, 7, 3, 1, 0, 1.05, 0.79, "BALANCED", 0, nowMs - 2 * 60_000L),
        CreatorEntity("@short_king", "Short King", 29500, true, 11, 7, 3, 1, 0, 0.92, 0.76, "BEARISH", 0, nowMs - 1 * 60_000L),
        CreatorEntity("@fahad_futures", "فهد فيوتشرز", 27400, true, 6, 4, 1, 1, 0, 1.10, 0.75, "BULLISH", 0, nowMs - 4 * 60_000L),
        CreatorEntity("@tarek_charts", "طارق شارت", 22900, true, 5, 3, 1, 1, 0, 0.85, 0.72, "BULLISH", 0, nowMs - 7 * 60_000L),
        CreatorEntity("@omar_risk", "عمر للمخاطر", 16800, true, 6, 4, 1, 1, 0, 1.02, 0.77, "BALANCED", 0, nowMs - 4 * 60_000L),
        CreatorEntity("@ripple_news_ar", "أخبار ريبل", 34000, true, 7, 2, 4, 1, 0, -0.35, 0.65, "BULLISH", 1, nowMs - 2 * 60_000L),
        CreatorEntity("@bot_shill_01", "PumpBot 01", 210, false, 6, 1, 4, 0, 1, -0.58, 0.45, "BULLISH", 6, nowMs - 3 * 60_000L)
    )

    fun generateSeedHistoricalCalls(
        nowMs: Long = System.currentTimeMillis(),
        marketTicks: Map<String, MarketTick> = emptyMap()
    ): List<TrackedCall> {
        val h = 60 * 60_000L
        val btc = marketTicks["BTCUSDT"]?.lastPrice ?: 89_500.0
        val sol = marketTicks["SOLUSDT"]?.lastPrice ?: 142.5
        val eth = marketTicks["ETHUSDT"]?.lastPrice ?: 3_250.0
        val xrp = marketTicks["XRPUSDT"]?.lastPrice ?: 0.62
        val doge = marketTicks["DOGEUSDT"]?.lastPrice ?: 0.16

        val list = mutableListOf<TrackedCall>()

        fun addBatch(
            creator: String,
            symbol: String,
            basePrice: Double,
            hits: Int,
            misses: Int,
            expired: Int,
            baseOffsetHours: Int
        ) {
            var idx = 0
            repeat(hits) {
                val posted = nowMs - (baseOffsetHours + idx * 3) * h
                list.add(
                    TrackedCall(
                        id = "seed_${creator}_${symbol}_h_$idx",
                        creatorId = creator,
                        symbol = symbol,
                        direction = if (idx % 3 == 0) "SHORT" else "LONG",
                        entryPrice = basePrice,
                        tp = if (idx % 3 == 0) basePrice * 0.97 else basePrice * 1.03,
                        sl = if (idx % 3 == 0) basePrice * 1.015 else basePrice * 0.985,
                        postedAt = posted,
                        expiresAt = posted + 24 * h,
                        status = TrackedCallStatus.HIT_TP.name,
                        resolvedAt = posted + 2 * h,
                        resolvedPrice = if (idx % 3 == 0) basePrice * 0.97 else basePrice * 1.03
                    )
                )
                idx++
            }
            repeat(misses) {
                val posted = nowMs - (baseOffsetHours + idx * 3) * h
                list.add(
                    TrackedCall(
                        id = "seed_${creator}_${symbol}_m_$idx",
                        creatorId = creator,
                        symbol = symbol,
                        direction = "LONG",
                        entryPrice = basePrice,
                        tp = basePrice * 1.03,
                        sl = basePrice * 0.985,
                        postedAt = posted,
                        expiresAt = posted + 24 * h,
                        status = TrackedCallStatus.HIT_SL.name,
                        resolvedAt = posted + 1 * h,
                        resolvedPrice = basePrice * 0.985
                    )
                )
                idx++
            }
            repeat(expired) {
                val posted = nowMs - (30 + idx * 4) * h
                list.add(
                    TrackedCall(
                        id = "seed_${creator}_${symbol}_e_$idx",
                        creatorId = creator,
                        symbol = symbol,
                        direction = "LONG",
                        entryPrice = basePrice,
                        tp = basePrice * 1.05,
                        sl = basePrice * 0.97,
                        postedAt = posted,
                        expiresAt = posted + 24 * h,
                        status = TrackedCallStatus.EXPIRED.name,
                        resolvedAt = posted + 24 * h,
                        resolvedPrice = basePrice * 1.004
                    )
                )
                idx++
            }
        }

        addBatch("@macro_desk", "BTCUSDT", btc, hits = 9, misses = 2, expired = 1, baseOffsetHours = 6)
        addBatch("@whale_pulse_ar", "SOLUSDT", sol, hits = 8, misses = 3, expired = 0, baseOffsetHours = 5)
        addBatch("@alpha_quant", "SOLUSDT", sol, hits = 7, misses = 3, expired = 0, baseOffsetHours = 7)
        addBatch("@short_king", "DOGEUSDT", doge, hits = 7, misses = 3, expired = 0, baseOffsetHours = 8)
        addBatch("@fahad_futures", "ETHUSDT", eth, hits = 4, misses = 1, expired = 0, baseOffsetHours = 9)
        addBatch("@tarek_charts", "SOLUSDT", sol, hits = 3, misses = 1, expired = 0, baseOffsetHours = 10)
        addBatch("@omar_risk", "DOGEUSDT", doge, hits = 4, misses = 1, expired = 0, baseOffsetHours = 11)
        addBatch("@ripple_news_ar", "XRPUSDT", xrp, hits = 2, misses = 4, expired = 0, baseOffsetHours = 12)
        addBatch("@bot_shill_01", "DOGEUSDT", doge, hits = 1, misses = 4, expired = 1, baseOffsetHours = 14)

        return list
    }
}
