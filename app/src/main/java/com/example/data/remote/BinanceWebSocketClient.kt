package com.example.data.remote

import com.example.security.SecretRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class LiveMiniTicker(
    val symbol: String,
    val lastPrice: Double,
    val openPrice: Double,
    val highPrice: Double,
    val lowPrice: Double,
    val quoteVolume: Double,
    val changePercent24h: Double,
    val timestampMs: Long
)

data class LiveMarkPrice(
    val symbol: String,
    val markPrice: Double,
    val fundingRate: Double,
    val timestampMs: Long
)

enum class WebSocketConnectionState(val labelAr: String) {
    DISCONNECTED("غير متصل"),
    CONNECTING("جاري الاتصال..."),
    CONNECTED("WebSocket مباشر"),
    ERROR("تعذر البث المباشر")
}

class BinanceWebSocketClient(
    private val client: OkHttpClient = BinanceNetworkModule.okHttpClient,
    val ringBuffer: MarketRingBuffer = MarketRingBuffer()
) {
    private var webSocket: WebSocket? = null
    private var sniperWebSocket: WebSocket? = null
    private var activeSniperSymbols: Set<String> = emptySet()

    private val _liveTickers = MutableStateFlow<Map<String, LiveMiniTicker>>(emptyMap())
    val liveTickers: StateFlow<Map<String, LiveMiniTicker>> = _liveTickers.asStateFlow()

    private val _liveMarkPrices = MutableStateFlow<Map<String, LiveMarkPrice>>(emptyMap())
    val liveMarkPrices: StateFlow<Map<String, LiveMarkPrice>> = _liveMarkPrices.asStateFlow()

    private val _connectionState = MutableStateFlow(WebSocketConnectionState.DISCONNECTED)
    val connectionState: StateFlow<WebSocketConnectionState> = _connectionState.asStateFlow()

    private val _hasLiveForceOrderStream = MutableStateFlow(false)
    val hasLiveForceOrderStream: StateFlow<Boolean> = _hasLiveForceOrderStream.asStateFlow()

    fun connect(trackedSymbols: Set<String> = emptySet()) {
        if (webSocket != null && _connectionState.value == WebSocketConnectionState.CONNECTED) {
            return
        }
        disconnect()
        _connectionState.value = WebSocketConnectionState.CONNECTING

        val request = Request.Builder()
            .url(COMBINED_STREAM_URL)
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _connectionState.value = WebSocketConnectionState.CONNECTED
                ringBuffer.markForceOrderStreamConnected(true)
                _hasLiveForceOrderStream.value = true
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val now = System.currentTimeMillis()
                    val trimmed = text.trim()
                    if (trimmed.startsWith("{")) {
                        val root = JSONObject(trimmed)
                        val stream = root.optString("stream")
                        val data = root.opt("data")
                        when {
                            stream.contains("miniTicker") && data is JSONArray -> {
                                handleMiniTickerArray(data, trackedSymbols, now)
                            }
                            stream.contains("markPrice") && data is JSONArray -> {
                                handleMarkPriceArray(data, trackedSymbols, now)
                            }
                            stream.contains("forceOrder") -> {
                                handleForceOrderData(data, now)
                            }
                        }
                    } else if (trimmed.startsWith("[")) {
                        // Defensive fallback if raw miniTicker array frame received
                        handleMiniTickerArray(JSONArray(trimmed), trackedSymbols, now)
                    }
                } catch (e: Exception) {
                    SecretRedactor.safeLogWarn("BinanceWS", "Failed parsing Futures stream frame", throwable = e)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                SecretRedactor.safeLogWarn("BinanceWS", "WebSocket error", throwable = t)
                _connectionState.value = WebSocketConnectionState.ERROR
                ringBuffer.markForceOrderStreamConnected(false)
                _hasLiveForceOrderStream.value = false
                this@BinanceWebSocketClient.webSocket = null
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _connectionState.value = WebSocketConnectionState.DISCONNECTED
                ringBuffer.markForceOrderStreamConnected(false)
                _hasLiveForceOrderStream.value = false
                this@BinanceWebSocketClient.webSocket = null
            }
        })
    }

    private fun handleMiniTickerArray(
        array: JSONArray,
        trackedSymbols: Set<String>,
        now: Long
    ) {
        val updates = HashMap<String, LiveMiniTicker>(_liveTickers.value)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val symbol = obj.optString("s").uppercase(Locale.US)
            if (!symbol.endsWith("USDT")) continue
            if (trackedSymbols.isNotEmpty() && symbol !in trackedSymbols) continue

            val close = obj.optString("c").toDoubleOrNull() ?: continue
            val open = obj.optString("o").toDoubleOrNull() ?: close
            val high = obj.optString("h").toDoubleOrNull() ?: close
            val low = obj.optString("l").toDoubleOrNull() ?: close
            val quoteVol = obj.optString("q").toDoubleOrNull() ?: 0.0
            val eventTime = obj.optLong("E", now).takeIf { it > 0L } ?: now
            val pct = if (open > 0.0) ((close - open) / open) * 100.0 else 0.0

            ringBuffer.recordMiniTicker(
                symbol = symbol,
                price = close,
                quoteVolume24h = quoteVol,
                timestampMs = eventTime
            )
            updates[symbol] = LiveMiniTicker(
                symbol = symbol,
                lastPrice = close,
                openPrice = open,
                highPrice = high,
                lowPrice = low,
                quoteVolume = quoteVol,
                changePercent24h = pct,
                timestampMs = eventTime
            )
        }
        _liveTickers.value = updates
    }

    private fun handleMarkPriceArray(
        array: JSONArray,
        trackedSymbols: Set<String>,
        now: Long
    ) {
        val updates = HashMap<String, LiveMarkPrice>(_liveMarkPrices.value)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val symbol = obj.optString("s").uppercase(Locale.US)
            if (!symbol.endsWith("USDT")) continue
            if (trackedSymbols.isNotEmpty() && symbol !in trackedSymbols) continue

            val mark = obj.optString("p").toDoubleOrNull() ?: continue
            val funding = obj.optString("r").toDoubleOrNull() ?: 0.0
            val ts = obj.optLong("E", now).takeIf { it > 0L } ?: now
            updates[symbol] = LiveMarkPrice(
                symbol = symbol,
                markPrice = mark,
                fundingRate = funding,
                timestampMs = ts
            )
        }
        _liveMarkPrices.value = updates
    }

    private fun handleForceOrderData(data: Any?, now: Long) {
        when (data) {
            is JSONObject -> parseSingleForceOrder(data, now)
            is JSONArray -> {
                for (i in 0 until data.length()) {
                    data.optJSONObject(i)?.let { parseSingleForceOrder(it, now) }
                }
            }
        }
    }

    private fun parseSingleForceOrder(obj: JSONObject, now: Long) {
        val order = obj.optJSONObject("o") ?: obj
        val symbol = order.optString("s").uppercase(Locale.US)
        if (!symbol.endsWith("USDT")) return
        val side = order.optString("S")
        val price = order.optString("ap").toDoubleOrNull()
            ?: order.optString("p").toDoubleOrNull()
            ?: return
        val qty = order.optString("q").toDoubleOrNull() ?: return
        val ts = order.optLong("T", obj.optLong("E", now)).takeIf { it > 0L } ?: now
        val notional = price * qty
        if (notional > 0.0) {
            ringBuffer.recordForceOrder(symbol = symbol, side = side, notionalUsdt = notional, timestampMs = ts)
            _hasLiveForceOrderStream.value = true
        }
    }

    fun subscribeSniperSymbols(symbols: Set<String>) {
        val normalized = symbols.map { it.trim().uppercase(Locale.US) }
            .filter { it.endsWith("USDT") && !it.contains("_") }
            .take(8)
            .toSet()
        if (normalized == activeSniperSymbols && sniperWebSocket != null) return
        sniperWebSocket?.close(1000, "Sniper symbols updated")
        sniperWebSocket = null
        activeSniperSymbols = normalized
        if (normalized.isEmpty()) return

        val streams = normalized.flatMap { sym ->
            val low = sym.lowercase(Locale.US)
            listOf("$low@aggTrade", "$low@depth20@100ms")
        }.joinToString("/")
        val request = Request.Builder()
            .url("wss://fstream.binance.com/stream?streams=$streams")
            .build()

        sniperWebSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val now = System.currentTimeMillis()
                    val root = JSONObject(text)
                    val stream = root.optString("stream")
                    val data = root.optJSONObject("data") ?: return
                    when {
                        stream.endsWith("@aggTrade") -> handleAggTradeFrame(data, now)
                        stream.contains("@depth") -> {
                            val sym = stream.substringBefore("@").uppercase(Locale.US)
                            handleDepthFrame(sym, data, now)
                        }
                    }
                } catch (_: Exception) {
                    // Ignore malformed sniper frame
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                sniperWebSocket = null
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                sniperWebSocket = null
            }
        })
    }

    private fun handleAggTradeFrame(obj: JSONObject, now: Long) {
        val sym = obj.optString("s").uppercase(Locale.US)
        if (!sym.endsWith("USDT")) return
        val price = obj.optString("p").toDoubleOrNull() ?: return
        val qty = obj.optString("q").toDoubleOrNull() ?: return
        val ts = obj.optLong("T", now).takeIf { it > 0L } ?: now
        val isBuyerMaker = obj.optBoolean("m", false)
        // m == false -> buyer is taker (aggressive buy)
        ringBuffer.recordAggTrade(
            symbol = sym,
            isTakerBuy = !isBuyerMaker,
            notionalUsdt = price * qty,
            timestampMs = ts
        )
    }

    private fun handleDepthFrame(symbol: String, obj: JSONObject, now: Long) {
        val bids = obj.optJSONArray("b") ?: obj.optJSONArray("bids") ?: return
        val asks = obj.optJSONArray("a") ?: obj.optJSONArray("asks") ?: return
        var bidSum = 0.0
        var askSum = 0.0
        var bestBid: Double? = null
        var bestAsk: Double? = null
        for (i in 0 until bids.length()) {
            val row = bids.optJSONArray(i) ?: continue
            val px = row.optString(0).toDoubleOrNull() ?: continue
            val qty = row.optString(1).toDoubleOrNull() ?: continue
            if (bestBid == null) bestBid = px
            bidSum += px * qty
        }
        for (i in 0 until asks.length()) {
            val row = asks.optJSONArray(i) ?: continue
            val px = row.optString(0).toDoubleOrNull() ?: continue
            val qty = row.optString(1).toDoubleOrNull() ?: continue
            if (bestAsk == null) bestAsk = px
            askSum += px * qty
        }
        val midPrice = if (bestBid != null && bestAsk != null) (bestBid + bestAsk) / 2.0 else null
        ringBuffer.recordOrderBookImbalance(symbol, bidSum, askSum, now, midPrice)
    }

    fun getLiquidations15m(symbol: String, nowMs: Long = System.currentTimeMillis()): LiquidationWindowStats? =
        ringBuffer.getLiquidations15m(symbol, nowMs)

    fun getWhaleFlow15m(symbol: String, nowMs: Long = System.currentTimeMillis()): WhaleFlowStats? =
        ringBuffer.getWhaleFlowStats15m(symbol, nowMs)

    fun getOrderBookImbalance(symbol: String, nowMs: Long = System.currentTimeMillis()): OrderBookImbalanceSnapshot? =
        ringBuffer.getOrderBookImbalance(symbol, nowMs)

    fun disconnect() {
        webSocket?.close(1000, "Client closed")
        webSocket = null
        sniperWebSocket?.close(1000, "Client closed")
        sniperWebSocket = null
        activeSniperSymbols = emptySet()
        _connectionState.value = WebSocketConnectionState.DISCONNECTED
        ringBuffer.markForceOrderStreamConnected(false)
        _hasLiveForceOrderStream.value = false
    }

    companion object {
        const val COMBINED_STREAM_URL =
            "wss://fstream.binance.com/stream?streams=!miniTicker@arr/!markPrice@arr/!forceOrder@arr"
    }
}
