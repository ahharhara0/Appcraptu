package com.example.engine

import com.example.domain.model.MoverAnalysisDetail
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

object MoversJsonCodec {
    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    private val detailAdapter by lazy {
        moshi.adapter(MoverAnalysisDetail::class.java)
    }

    private val candlesAdapter by lazy {
        val listType = Types.newParameterizedType(List::class.java, KlineCandle::class.java)
        moshi.adapter<List<KlineCandle>>(listType)
    }

    fun encodeDetail(detail: MoverAnalysisDetail): String = detailAdapter.toJson(detail)

    fun decodeDetail(json: String?): MoverAnalysisDetail? {
        if (json.isNullOrBlank()) return null
        return runCatching { detailAdapter.fromJson(json) }.getOrNull()
    }

    fun encodeCandles(candles: List<KlineCandle>): String = candlesAdapter.toJson(candles)

    fun decodeCandles(json: String?): List<KlineCandle> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching { candlesAdapter.fromJson(json) }.getOrNull() ?: emptyList()
    }
}
