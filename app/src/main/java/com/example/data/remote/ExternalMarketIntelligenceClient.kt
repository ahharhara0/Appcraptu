package com.example.data.remote

import com.example.data.local.SecureSecretsStore
import com.example.domain.model.CoinGlassSnapshot
import com.example.domain.model.CrossExchangeSnapshot
import com.example.domain.model.DexOnChainSnapshot
import com.example.domain.model.GlobalMacroSnapshot
import com.example.domain.model.HyperliquidWhaleSummary
import com.example.domain.model.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Aggregates keyless & optional-key external crypto market intelligence APIs for short-term confirmation:
 * - CoinGecko Global (BTC Dominance, ETH Dominance, Total MCap 24h%)
 * - Alternative.me Fear & Greed Index
 * - Bybit v5 Public API (Linear Perp OI + Funding)
 * - OKX v5 Public API (USDT-SWAP OI + Funding)
 * - DexScreener Public API (On-chain DEX liquidity, 1h/24h volume & buy/sell txns)
 * - CoinGlass API (Optional user-provided key for cross-exchange liquidations)
 */
class ExternalMarketIntelligenceClient(
    private val secretsStore: SecureSecretsStore? = null,
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient
) {
    @Volatile
    private var cachedMacro: Pair<Long, GlobalMacroSnapshot>? = null
    @Volatile
    private var cachedHyperliquidCtx: Pair<Long, Map<String, Pair<Double?, Double?>>>? = null
    @Volatile
    private var cachedWhaleSummary: Triple<Long, String, HyperliquidWhaleSummary>? = null
    private val crossExchangeCache = ConcurrentHashMap<String, Pair<Long, CrossExchangeSnapshot>>()
    private val dexCache = ConcurrentHashMap<String, Pair<Long, DexOnChainSnapshot>>()

    suspend fun fetchGlobalMacroSnapshot(
        forceRefresh: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): GlobalMacroSnapshot = withContext(Dispatchers.IO) {
        val cached = cachedMacro
        if (!forceRefresh && cached != null && (nowMs - cached.first) < MACRO_TTL_MS) {
            return@withContext cached.second
        }

        val (cgPair, fngPair) = coroutineScope {
            val cg = async { fetchCoinGeckoGlobal() }
            val fng = async { fetchFearAndGreed() }
            cg.await() to fng.await()
        }

        val snapshot = GlobalMacroSnapshot(
            btcDominancePct = cgPair?.first,
            ethDominancePct = cgPair?.second,
            totalMarketCapChange24hPct = cgPair?.third,
            fearGreedIndex = fngPair?.first,
            fearGreedLabel = fngPair?.second,
            updatedAtMs = nowMs
        )
        cachedMacro = nowMs to snapshot
        snapshot
    }

    suspend fun fetchCrossExchangeSnapshot(
        symbol: String,
        binanceOiUsdt: Double?,
        binanceFundingPct: Double?,
        includeHyperliquid: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): CrossExchangeSnapshot = withContext(Dispatchers.IO) {
        val cleanSym = symbol.trim().uppercase(Locale.US)
        val base = cleanSym.removeSuffix("USDT")
        val cached = crossExchangeCache[cleanSym]
        if (cached != null && (nowMs - cached.first) < SYMBOL_TTL_MS) {
            return@withContext cached.second
        }

        val (bybitData, okxData, hlMap) = coroutineScope {
            val bybitDef = async { fetchBybitLinearInfo(cleanSym) }
            val okxDef = async { fetchOkxSwapInfo(base) }
            val hlDef = async { if (includeHyperliquid) fetchHyperliquidAssetContexts(nowMs) else emptyMap() }
            Triple(bybitDef.await(), okxDef.await(), hlDef.await())
        }
        val hlData = hlMap[base]

        val snapshot = computeCrossExchangeAgreement(
            symbol = cleanSym,
            binanceOiUsdt = binanceOiUsdt,
            binanceFundingPct = binanceFundingPct,
            bybitOiUsdt = bybitData?.first,
            bybitFundingPct = bybitData?.second,
            okxOiUsdt = okxData?.first,
            okxFundingPct = okxData?.second,
            hyperliquidOiUsdt = hlData?.first,
            hyperliquidFundingPct = hlData?.second
        )
        crossExchangeCache[cleanSym] = nowMs to snapshot
        snapshot
    }

    suspend fun fetchHyperliquidAssetContexts(
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, Pair<Double?, Double?>> = withContext(Dispatchers.IO) {
        val cached = cachedHyperliquidCtx
        if (cached != null && (nowMs - cached.first) < HL_CTX_TTL_MS) {
            return@withContext cached.second
        }
        val parsed = runCatching {
            val reqBody = """{"type":"metaAndAssetCtxs"}""".toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder()
                .url(HYPERLIQUID_INFO_URL)
                .post(reqBody)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyMap()
                parseHyperliquidMetaAndAssetCtxs(resp.body?.string().orEmpty())
            }
        }.getOrDefault(emptyMap())
        if (parsed.isNotEmpty()) {
            cachedHyperliquidCtx = nowMs to parsed
        }
        parsed
    }

    suspend fun fetchHyperliquidWhaleSummary(
        walletsCsv: String,
        nowMs: Long = System.currentTimeMillis()
    ): HyperliquidWhaleSummary? = withContext(Dispatchers.IO) {
        val addresses = walletsCsv.split(",", "\n", " ")
            .map { it.trim() }
            .filter { it.startsWith("0x") && it.length >= 20 }
            .distinct()
            .take(5)
        if (addresses.isEmpty()) return@withContext null

        val key = addresses.joinToString(",")
        val cached = cachedWhaleSummary
        if (cached != null && cached.second == key && (nowMs - cached.first) < HL_WHALE_TTL_MS) {
            return@withContext cached.third
        }

        val summaries = coroutineScope {
            addresses.map { addr ->
                async {
                    runCatching {
                        val payload = JSONObject().apply {
                            put("type", "clearinghouseState")
                            put("user", addr)
                        }.toString().toRequestBody(JSON_MEDIA_TYPE)
                        val req = Request.Builder()
                            .url(HYPERLIQUID_INFO_URL)
                            .post(payload)
                            .header("Accept", "application/json")
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) null else resp.body?.string()
                        }
                    }.getOrNull()
                }
            }.mapNotNull { it.await() }
        }

        val aggregated = aggregateHyperliquidWhaleStates(
            walletCount = addresses.size,
            rawBodies = summaries,
            nowMs = nowMs
        )
        if (aggregated != null) {
            cachedWhaleSummary = Triple(nowMs, key, aggregated)
        }
        aggregated
    }

    suspend fun fetchDexOnChainSnapshot(
        symbol: String,
        nowMs: Long = System.currentTimeMillis()
    ): DexOnChainSnapshot? = withContext(Dispatchers.IO) {
        val base = symbol.trim().uppercase(Locale.US).removeSuffix("USDT")
        if (base.isBlank()) return@withContext null
        val cached = dexCache[base]
        if (cached != null && (nowMs - cached.first) < DEX_TTL_MS) {
            return@withContext cached.second
        }
        val fetched = runCatching {
            val encoded = URLEncoder.encode(base, "UTF-8")
            val req = Request.Builder()
                .url("https://api.dexscreener.com/latest/dex/search?q=$encoded")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                parseDexScreenerSearch(base, body)
            }
        }.getOrNull()
        if (fetched != null) {
            dexCache[base] = nowMs to fetched
        }
        fetched
    }

    suspend fun fetchOptionalCoinGlass(symbol: String): CoinGlassSnapshot? = withContext(Dispatchers.IO) {
        val apiKey = secretsStore?.getCoinGlassApiKey().orEmpty()
        if (apiKey.isBlank()) return@withContext null
        val base = symbol.trim().uppercase(Locale.US).removeSuffix("USDT")
        if (base.isBlank()) return@withContext null

        runCatching {
            val req = Request.Builder()
                .url("https://open-api-v3.coinglass.com/api/futures/liquidation/info?symbol=$base&range=1h")
                .header("CG-API-KEY", apiKey)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val root = JSONObject(resp.body?.string().orEmpty())
                val data = root.optJSONObject("data") ?: return@runCatching null
                CoinGlassSnapshot(
                    symbol = symbol,
                    totalLiqLong1hUsdt = data.optDouble("longLiquidationUsd", 0.0).takeIf { it > 0.0 },
                    totalLiqShort1hUsdt = data.optDouble("shortLiquidationUsd", 0.0).takeIf { it > 0.0 },
                    totalOiAllExchangesUsdt = data.optDouble("openInterestUsd", 0.0).takeIf { it > 0.0 }
                )
            }
        }.getOrNull()
    }

    private fun fetchCoinGeckoGlobal(): Triple<Double?, Double?, Double?>? = runCatching {
        val key = secretsStore?.getApiKey(SourceId.COINGECKO_TRENDING).orEmpty()
        val reqBuilder = Request.Builder()
            .url("https://api.coingecko.com/api/v3/global")
            .header("Accept", "application/json")
        if (key.isNotBlank()) reqBuilder.header("x-cg-demo-api-key", key)
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val data = JSONObject(resp.body?.string().orEmpty()).optJSONObject("data")
                ?: return@runCatching null
            val mcapMap = data.optJSONObject("market_cap_percentage")
            val btcDom = mcapMap?.optDouble("btc")?.takeIf { !it.isNaN() && it > 0.0 }
            val ethDom = mcapMap?.optDouble("eth")?.takeIf { !it.isNaN() && it > 0.0 }
            val mcapChg = data.optDouble("market_cap_change_percentage_24h_usd")
                .takeIf { !it.isNaN() }
            Triple(btcDom, ethDom, mcapChg)
        }
    }.getOrNull()

    private fun fetchFearAndGreed(): Pair<Int, String>? = runCatching {
        val req = Request.Builder()
            .url("https://api.alternative.me/fng/?limit=1")
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val data = JSONObject(resp.body?.string().orEmpty())
                .optJSONArray("data")
                ?.optJSONObject(0)
                ?: return@runCatching null
            val value = data.optString("value").toIntOrNull() ?: return@runCatching null
            val label = data.optString("value_classification").ifBlank { "Neutral" }
            value to label
        }
    }.getOrNull()

    private fun fetchBybitLinearInfo(symbol: String): Pair<Double?, Double?>? = runCatching {
        val req = Request.Builder()
            .url("https://api.bybit.com/v5/market/tickers?category=linear&symbol=$symbol")
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val list = JSONObject(resp.body?.string().orEmpty())
                .optJSONObject("result")
                ?.optJSONArray("list")
                ?: return@runCatching null
            val item = list.optJSONObject(0) ?: return@runCatching null
            val oiValue = item.optString("openInterestValue").toDoubleOrNull()
            val fundingPct = item.optString("fundingRate").toDoubleOrNull()?.times(100.0)
            oiValue to fundingPct
        }
    }.getOrNull()

    private fun fetchOkxSwapInfo(base: String): Pair<Double?, Double?>? = runCatching {
        val instId = "$base-USDT-SWAP"
        var fundingPct: Double? = null
        var oiUsd: Double? = null

        val fundReq = Request.Builder()
            .url("https://www.okx.com/api/v5/public/funding-rate?instId=$instId")
            .header("Accept", "application/json")
            .build()
        client.newCall(fundReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val item = JSONObject(resp.body?.string().orEmpty())
                    .optJSONArray("data")
                    ?.optJSONObject(0)
                fundingPct = item?.optString("fundingRate")?.toDoubleOrNull()?.times(100.0)
            }
        }

        val oiReq = Request.Builder()
            .url("https://www.okx.com/api/v5/public/open-interest?instType=SWAP&instId=$instId")
            .header("Accept", "application/json")
            .build()
        client.newCall(oiReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val item = JSONObject(resp.body?.string().orEmpty())
                    .optJSONArray("data")
                    ?.optJSONObject(0)
                oiUsd = item?.optString("oiUsd")?.toDoubleOrNull()
                    ?: item?.optString("oiCcy")?.toDoubleOrNull()
            }
        }
        if (fundingPct == null && oiUsd == null) null else (oiUsd to fundingPct)
    }.getOrNull()

    companion object {
        private const val MACRO_TTL_MS = 10 * 60_000L
        private const val SYMBOL_TTL_MS = 3 * 60_000L
        private const val DEX_TTL_MS = 5 * 60_000L
        private const val HL_CTX_TTL_MS = 2 * 60_000L
        private const val HL_WHALE_TTL_MS = 3 * 60_000L
        private const val HYPERLIQUID_INFO_URL = "https://api.hyperliquid.xyz/info"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val moshi: Moshi by lazy { Moshi.Builder().build() }
        private val anyListAdapter by lazy {
            val type = Types.newParameterizedType(List::class.java, Any::class.java)
            moshi.adapter<List<Any>>(type)
        }
        private val anyMapAdapter by lazy {
            val type = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            moshi.adapter<Map<String, Any>>(type)
        }

        private fun Any?.asDouble(): Double? = when (this) {
            is Number -> toDouble()
            is String -> toDoubleOrNull()
            else -> null
        }

        fun parseHyperliquidMetaAndAssetCtxs(jsonBody: String): Map<String, Pair<Double?, Double?>> {
            if (jsonBody.isBlank()) return emptyMap()
            val root = runCatching { anyListAdapter.fromJson(jsonBody) }.getOrNull() ?: return emptyMap()
            if (root.size < 2) return emptyMap()
            val metaMap = root[0] as? Map<*, *> ?: return emptyMap()
            val universe = metaMap["universe"] as? List<*> ?: return emptyMap()
            val ctxs = root[1] as? List<*> ?: return emptyMap()
            val count = minOf(universe.size, ctxs.size)
            val out = HashMap<String, Pair<Double?, Double?>>(count)
            for (i in 0 until count) {
                val uItem = universe[i] as? Map<*, *> ?: continue
                val coin = (uItem["name"] as? String)?.uppercase(Locale.US).orEmpty()
                if (coin.isBlank()) continue
                val ctx = ctxs[i] as? Map<*, *> ?: continue
                val markPx = ctx["markPx"].asDouble() ?: 0.0
                val oiCoins = ctx["openInterest"].asDouble()
                val oiUsdt = if (oiCoins != null && markPx > 0.0) oiCoins * markPx else null
                // Hyperliquid reports 1h funding rate -> normalize x8 to compare with 8h Binance/Bybit/OKX funding %
                val funding8hPct = ctx["funding"].asDouble()?.times(8.0 * 100.0)
                if (oiUsdt != null || funding8hPct != null) {
                    out[coin] = oiUsdt to funding8hPct
                }
            }
            return out
        }

        fun aggregateHyperliquidWhaleStates(
            walletCount: Int,
            rawBodies: List<String>,
            nowMs: Long = System.currentTimeMillis()
        ): HyperliquidWhaleSummary? {
            if (rawBodies.isEmpty()) return null
            var longUsd = 0.0
            var shortUsd = 0.0
            var posCount = 0
            val perAssetLong = HashMap<String, Double>()
            val perAssetShort = HashMap<String, Double>()

            for (body in rawBodies) {
                val root = runCatching { anyMapAdapter.fromJson(body) }.getOrNull() ?: continue
                val positions = root["assetPositions"] as? List<*> ?: continue
                for (entry in positions) {
                    val wrapper = entry as? Map<*, *> ?: continue
                    val pos = wrapper["position"] as? Map<*, *> ?: continue
                    val coin = (pos["coin"] as? String)?.uppercase(Locale.US).orEmpty()
                    val szi = pos["szi"].asDouble() ?: continue
                    if (abs(szi) < 1e-9) continue
                    val valUsd = abs(pos["positionValue"].asDouble() ?: 0.0)
                    if (valUsd <= 0.0) continue
                    posCount++
                    if (szi > 0.0) {
                        longUsd += valUsd
                        if (coin.isNotBlank()) perAssetLong[coin] = (perAssetLong[coin] ?: 0.0) + valUsd
                    } else {
                        shortUsd += valUsd
                        if (coin.isNotBlank()) perAssetShort[coin] = (perAssetShort[coin] ?: 0.0) + valUsd
                    }
                }
            }

            val total = longUsd + shortUsd
            if (total <= 0.0) {
                return HyperliquidWhaleSummary(
                    trackedWalletsCount = walletCount,
                    activePositionsCount = 0,
                    netWhaleBiasPct = 0.0,
                    totalNotionalUsdt = 0.0,
                    dominantBiasLabelAr = "لا توجد مراكز حيتان نشطة حالياً",
                    updatedAtMs = nowMs
                )
            }

            val netBias = (((longUsd - shortUsd) / total) * 100.0).coerceIn(-100.0, 100.0)
            val perAssetShare = (perAssetLong.keys + perAssetShort.keys).associateWith { coin ->
                val l = perAssetLong[coin] ?: 0.0
                val s = perAssetShort[coin] ?: 0.0
                val t = l + s
                if (t > 0.0) (l / t) * 100.0 else 50.0
            }
            val label = when {
                netBias >= 25.0 -> "شراء حيتان (${String.format(Locale.US, "%.0f%%", (longUsd / total) * 100.0)} Long)"
                netBias <= -25.0 -> "بيع حيتان (${String.format(Locale.US, "%.0f%%", (shortUsd / total) * 100.0)} Short)"
                else -> "تمركز متوازن (Long/Short)"
            }

            return HyperliquidWhaleSummary(
                trackedWalletsCount = walletCount,
                activePositionsCount = posCount,
                netWhaleBiasPct = netBias,
                totalNotionalUsdt = total,
                dominantBiasLabelAr = label,
                perAssetLongSharePct = perAssetShare,
                updatedAtMs = nowMs
            )
        }

        fun parseDexScreenerSearch(baseSymbol: String, jsonBody: String): DexOnChainSnapshot? {
            if (jsonBody.isBlank()) return null
            val pairs = runCatching { JSONObject(jsonBody).optJSONArray("pairs") }.getOrNull()
                ?: return null
            val cleanBase = baseSymbol.trim().uppercase(Locale.US)
            var best: DexOnChainSnapshot? = null
            for (i in 0 until pairs.length()) {
                val obj = pairs.optJSONObject(i) ?: continue
                val baseTok = obj.optJSONObject("baseToken")?.optString("symbol")?.uppercase(Locale.US).orEmpty()
                if (baseTok != cleanBase) continue
                val liq = obj.optJSONObject("liquidity")?.optDouble("usd", 0.0) ?: 0.0
                val volObj = obj.optJSONObject("volume")
                val vol1h = volObj?.optDouble("h1", 0.0) ?: 0.0
                val vol24h = volObj?.optDouble("h24", 0.0) ?: 0.0
                val txns1h = obj.optJSONObject("txns")?.optJSONObject("h1")
                val buys = txns1h?.optInt("buys", 0) ?: 0
                val sells = txns1h?.optInt("sells", 0) ?: 0
                val chain = obj.optString("chainId")
                if (best == null || liq > best.dexLiquidityUsdt) {
                    best = DexOnChainSnapshot(
                        symbol = "${cleanBase}USDT",
                        dexLiquidityUsdt = liq,
                        dexVolume1hUsdt = vol1h,
                        dexVolume24hUsdt = vol24h,
                        buyTxns1h = buys,
                        sellTxns1h = sells,
                        chainId = chain
                    )
                }
            }
            return best
        }

        fun computeCrossExchangeAgreement(
            symbol: String,
            binanceOiUsdt: Double?,
            binanceFundingPct: Double?,
            bybitOiUsdt: Double?,
            bybitFundingPct: Double?,
            okxOiUsdt: Double?,
            okxFundingPct: Double?,
            hyperliquidOiUsdt: Double? = null,
            hyperliquidFundingPct: Double? = null
        ): CrossExchangeSnapshot {
            var score = 0
            val activePlatforms = listOfNotNull(binanceOiUsdt, bybitOiUsdt, okxOiUsdt, hyperliquidOiUsdt).size
            if (activePlatforms >= 2) score += 22
            if (activePlatforms >= 3) score += 15
            if (activePlatforms >= 4) score += 10

            val fundings = listOfNotNull(binanceFundingPct, bybitFundingPct, okxFundingPct, hyperliquidFundingPct)
            if (fundings.size >= 2) {
                val allPositive = fundings.all { it > 0.0 }
                val allNegative = fundings.all { it < 0.0 }
                val maxSpread = (fundings.max() - fundings.min())
                if (allPositive || allNegative || maxSpread <= 0.025) {
                    score += 30
                }
                val avgFunding = fundings.average()
                if (abs(avgFunding) >= 0.05) {
                    score -= 35 // Extreme crowded funding across ALL exchanges
                }
            }

            val summary = buildString {
                append("تأكيد $activePlatforms منصات")
                if (bybitOiUsdt != null) append(" • Bybit OI $${compactUsd(bybitOiUsdt)}")
                if (okxOiUsdt != null) append(" • OKX OI $${compactUsd(okxOiUsdt)}")
                if (hyperliquidOiUsdt != null) append(" • Hyperliquid $${compactUsd(hyperliquidOiUsdt)}")
                if (fundings.isNotEmpty()) {
                    append(" • متوسط تمويل ${String.format(Locale.US, "%+.3f%%", fundings.average())}")
                }
            }

            return CrossExchangeSnapshot(
                symbol = symbol,
                bybitOiUsdt = bybitOiUsdt,
                bybitFundingPct = bybitFundingPct,
                okxOiUsdt = okxOiUsdt,
                okxFundingPct = okxFundingPct,
                hyperliquidOiUsdt = hyperliquidOiUsdt,
                hyperliquidFundingPct = hyperliquidFundingPct,
                agreementScore = score.coerceIn(-100, 100),
                summaryAr = summary
            )
        }

        private fun compactUsd(v: Double): String = when {
            v >= 1_000_000_000.0 -> String.format(Locale.US, "%.2fB", v / 1_000_000_000.0)
            v >= 1_000_000.0 -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
            v >= 1_000.0 -> String.format(Locale.US, "%.0fK", v / 1_000.0)
            else -> String.format(Locale.US, "%.0f", v)
        }
    }
}
