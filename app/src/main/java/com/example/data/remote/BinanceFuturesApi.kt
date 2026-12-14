package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

data class BinanceTicker24hDto(
    @Json(name = "symbol") val symbol: String,
    @Json(name = "priceChangePercent") val priceChangePercent: String? = null,
    @Json(name = "lastPrice") val lastPrice: String? = null,
    @Json(name = "highPrice") val highPrice: String? = null,
    @Json(name = "lowPrice") val lowPrice: String? = null,
    @Json(name = "quoteVolume") val quoteVolume: String? = null
)

data class BinancePremiumIndexDto(
    @Json(name = "symbol") val symbol: String,
    @Json(name = "markPrice") val markPrice: String? = null,
    @Json(name = "lastFundingRate") val lastFundingRate: String? = null
)

data class BinanceDepthDto(
    @Json(name = "bids") val bids: List<List<String>> = emptyList(),
    @Json(name = "asks") val asks: List<List<String>> = emptyList()
)

data class BinanceOpenInterestHistDto(
    @Json(name = "symbol") val symbol: String? = null,
    @Json(name = "sumOpenInterest") val sumOpenInterest: String? = null,
    @Json(name = "sumOpenInterestValue") val sumOpenInterestValue: String? = null,
    @Json(name = "timestamp") val timestamp: Long = 0L
)

data class BinanceOpenInterestNowDto(
    @Json(name = "symbol") val symbol: String? = null,
    @Json(name = "openInterest") val openInterest: String? = null,
    @Json(name = "time") val time: Long = 0L
)

data class BinanceLongShortRatioDto(
    @Json(name = "symbol") val symbol: String? = null,
    @Json(name = "longShortRatio") val longShortRatio: String? = null,
    @Json(name = "longAccount") val longAccount: String? = null,
    @Json(name = "shortAccount") val shortAccount: String? = null,
    @Json(name = "timestamp") val timestamp: Long = 0L
)

data class BinanceSymbolInfoDto(
    @Json(name = "symbol") val symbol: String,
    @Json(name = "quoteAsset") val quoteAsset: String? = null,
    @Json(name = "contractType") val contractType: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "onboardDate") val onboardDate: Long = 0L
)

data class BinanceTakerRatioDto(
    @Json(name = "buySellRatio") val buySellRatio: String? = null,
    @Json(name = "buyVol") val buyVol: String? = null,
    @Json(name = "sellVol") val sellVol: String? = null,
    @Json(name = "timestamp") val timestamp: Long = 0L
)

data class BinanceAggTradeDto(
    @Json(name = "a") val aggId: Long = 0L,
    @Json(name = "p") val price: String? = null,
    @Json(name = "q") val qty: String? = null,
    @Json(name = "T") val timestamp: Long = 0L,
    @Json(name = "m") val isBuyerMaker: Boolean = false
)

data class BinanceSpotPriceDto(
    @Json(name = "symbol") val symbol: String = "",
    @Json(name = "price") val price: String? = null
)

data class BinanceExchangeInfoDto(
    @Json(name = "symbols") val symbols: List<BinanceSymbolInfoDto> = emptyList()
)

interface BinanceFuturesApi {
    @GET("fapi/v1/ticker/24hr")
    suspend fun getAllTickers24h(): List<BinanceTicker24hDto>

    @GET("fapi/v1/premiumIndex")
    suspend fun getAllPremiumIndex(): List<BinancePremiumIndexDto>

    @GET("fapi/v1/klines")
    suspend fun getKlines(
        @Query("symbol") symbol: String,
        @Query("interval") interval: String = "15m",
        @Query("limit") limit: Int = 32,
        @Query("startTime") startTime: Long? = null,
        @Query("endTime") endTime: Long? = null
    ): List<List<Any>>

    @GET("fapi/v1/depth")
    suspend fun getOrderBookDepth(
        @Query("symbol") symbol: String,
        @Query("limit") limit: Int = 10
    ): BinanceDepthDto

    @GET("fapi/v1/openInterest")
    suspend fun getCurrentOpenInterest(
        @Query("symbol") symbol: String
    ): BinanceOpenInterestNowDto

    @GET("futures/data/openInterestHist")
    suspend fun getOpenInterestHist(
        @Query("symbol") symbol: String,
        @Query("period") period: String = "15m",
        @Query("limit") limit: Int = 4
    ): List<BinanceOpenInterestHistDto>

    @GET("futures/data/globalLongShortAccountRatio")
    suspend fun getGlobalLongShortAccountRatio(
        @Query("symbol") symbol: String,
        @Query("period") period: String = "15m",
        @Query("limit") limit: Int = 2
    ): List<BinanceLongShortRatioDto>

    @GET("futures/data/topLongShortPositionRatio")
    suspend fun getTopLongShortPositionRatio(
        @Query("symbol") symbol: String,
        @Query("period") period: String = "15m",
        @Query("limit") limit: Int = 2
    ): List<BinanceLongShortRatioDto>

    @GET("futures/data/takerlongshortRatio")
    suspend fun getTakerLongShortRatio(
        @Query("symbol") symbol: String,
        @Query("period") period: String = "5m",
        @Query("limit") limit: Int = 3
    ): List<BinanceTakerRatioDto>

    @GET("fapi/v1/aggTrades")
    suspend fun getAggTrades(
        @Query("symbol") symbol: String,
        @Query("limit") limit: Int = 120
    ): List<BinanceAggTradeDto>

    @GET("fapi/v1/exchangeInfo")
    suspend fun getExchangeInfo(): BinanceExchangeInfoDto
}

interface BinancePublicMirrorApi {
    @GET("api/v3/ticker/24hr")
    suspend fun getAllSpotTickers24h(): List<BinanceTicker24hDto>

    @GET("api/v3/ticker/price")
    suspend fun getSpotPrice(
        @Query("symbol") symbol: String
    ): BinanceSpotPriceDto

    @GET("api/v3/klines")
    suspend fun getSpotKlines(
        @Query("symbol") symbol: String,
        @Query("interval") interval: String = "15m",
        @Query("limit") limit: Int = 32,
        @Query("startTime") startTime: Long? = null,
        @Query("endTime") endTime: Long? = null
    ): List<List<Any>>

    @GET("api/v3/depth")
    suspend fun getSpotDepth(
        @Query("symbol") symbol: String,
        @Query("limit") limit: Int = 10
    ): BinanceDepthDto
}

object BinanceNetworkModule {
    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    private val binanceWeightInterceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.url.host.contains("binance.com", ignoreCase = true)) {
            val weight = response.header("X-MBX-USED-WEIGHT-1M")
                ?: response.header("X-MBX-USED-WEIGHT")
            val retryAfter = response.header("Retry-After")
            BinanceRateLimiter.shared.observeHeaders(weight, retryAfter)
        }
        response
    }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(binanceWeightInterceptor)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    val futuresApi: BinanceFuturesApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://fapi.binance.com/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(BinanceFuturesApi::class.java)
    }

    val mirrorApi: BinancePublicMirrorApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://data-api.binance.vision/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(BinancePublicMirrorApi::class.java)
    }
}
