package com.example.engine

import com.example.data.local.SocialPostEntity
import com.example.data.local.TrackedCall
import com.example.data.local.TrackedCallStatus
import com.example.data.remote.RawSquarePostInput
import com.example.data.sources.RawPost
import kotlin.math.abs

class LightweightAiEngine {

    private data class CoinAlias(
        val symbol: String,
        val aliases: List<String>
    )

    private val supportedCoins = listOf(
        CoinAlias("SOLUSDT", listOf("sol", "solusdt", "sol/usdt", "solana", "سولانا", "سول")),
        CoinAlias("BTCUSDT", listOf("btc", "btcusdt", "btc/usdt", "bitcoin", "بيتكوين", "بتكوين")),
        CoinAlias("ETHUSDT", listOf("eth", "ethusdt", "eth/usdt", "ethereum", "ايثيريوم", "إيثيريوم", "ايثريوم")),
        CoinAlias("XRPUSDT", listOf("xrp", "xrpusdt", "xrp/usdt", "ripple", "ريبل", "اكس ار بي")),
        CoinAlias("DOGEUSDT", listOf("doge", "dogeusdt", "doge/usdt", "dogecoin", "دوج", "دوجكوين")),
        CoinAlias("BNBUSDT", listOf("bnb", "bnbusdt", "bnb/usdt", "بينانس")),
        CoinAlias("PEPEUSDT", listOf("pepe", "pepeusdt", "pepe/usdt", "بيبي")),
        CoinAlias("SUIUSDT", listOf("sui", "suiusdt", "sui/usdt", "سوي")),
        CoinAlias("AVAXUSDT", listOf("avax", "avaxusdt", "avax/usdt", "avalanche", "أفالانش", "افالانش")),
        CoinAlias("LINKUSDT", listOf("link", "linkusdt", "link/usdt", "chainlink", "تشين لينك", "لينك")),
        CoinAlias("ARBUSDT", listOf("arb", "arbusdt", "arb/usdt", "arbitrum", "اربيتروم")),
        CoinAlias("TONUSDT", listOf("ton", "tonusdt", "ton/usdt", "toncoin", "تون")),
        CoinAlias("ADAUSDT", listOf("ada", "adausdt", "ada/usdt", "cardano", "كاردانو")),
        CoinAlias("NEARUSDT", listOf("near", "nearusdt", "near/usdt", "نير")),
        CoinAlias("WIFUSDT", listOf("wif", "wifusdt", "wif/usdt", "dogwifhat")),
        CoinAlias("INJUSDT", listOf("inj", "injusdt", "inj/usdt", "injective")),
        CoinAlias("APTUSDT", listOf("apt", "aptusdt", "apt/usdt", "aptos")),
        CoinAlias("OPUSDT", listOf("op", "opusdt", "op/usdt", "optimism")),
        CoinAlias("FETUSDT", listOf("fet", "fetusdt", "fet/usdt", "asi")),
        CoinAlias("TIAUSDT", listOf("tia", "tiausdt", "tia/usdt", "celestia"))
    )

    @Volatile
    private var dynamicBinanceSymbols: Set<String> = supportedCoins.map { it.symbol }.toSet()

    fun updateKnownBinanceSymbols(symbols: Collection<String>) {
        val normalized = symbols.mapNotNull { raw ->
            val upper = raw.trim().uppercase()
            if (upper.endsWith("USDT") && upper.length >= 6) upper else null
        }.toSet()
        if (normalized.isNotEmpty()) {
            dynamicBinanceSymbols = normalized + supportedCoins.map { it.symbol }
        }
    }

    private val bullishTerms = listOf(
        "long", "bullish", "breakout", "pump", "buy", "moon", "accumulate", "support hold",
        "golden cross", "upside", "rally", "bounce", "higher high", "entry long", "tp",
        "صعود", "صعودي", "شراء", "اختراق", "انفجار سعري", "تجميع", "دعم قوي", "فرصة شراء",
        "ايجابي", "إيجابي", "الهدف", "أهداف", "ارتداد", "زخم شرائي", "تجاوز المقاومة", "لونج"
    )

    private val bearishTerms = listOf(
        "short", "bearish", "breakdown", "dump", "sell", "crash", "overbought", "rejection",
        "resistance fail", "downside", "correction", "liquidity sweep down", "entry short",
        "هبوط", "هبوطي", "بيع", "كسر دعم", "تصحيح", "سلبي", "انهيار", "تشبع شرائي",
        "رفض سعري", "ضغط بيعي", "جني أرباح", "شورت", "هبوط حاد"
    )

    private val negationTerms = listOf(
        "not ", "don't ", "avoid ", "fake ", "failed ", "no ", "invalid",
        "لا ", "ليس ", "تجنب ", "احذر ", "فشل ", "كاذب ", "بدون "
    )

    fun processBatch(inputs: List<RawSquarePostInput>): List<SocialPostEntity> {
        val sorted = inputs.sortedBy { it.createdAtMs }
        val processed = mutableListOf<SocialPostEntity>()
        val seenClusters = mutableListOf<Pair<String, Set<String>>>() // (symbol+clusterId, tokens)

        for (item in sorted) {
            val lang = detectLanguage(item.text)
            val symbol = extractSymbol(item.text)
            val (sentiment, confidence) = classifySentiment(item.text)
            val (tp, sl) = extractPrices(item.text)
            val entry = extractEntryPrice(item.text)
            val timeframe = extractTimeframe(item.text)

            val tokens = normalizeTokens(item.text)
            var isDup = false
            var clusterId: String? = null

            for ((existingKey, existingTokens) in seenClusters) {
                val existingSymbol = existingKey.substringBefore("|")
                if (existingSymbol == symbol && jaccardSimilarity(tokens, existingTokens) >= 0.72) {
                    isDup = true
                    clusterId = existingKey.substringAfter("|")
                    break
                }
            }

            if (!isDup) {
                val newCluster = "cl_${symbol}_${processed.size}"
                seenClusters.add("$symbol|$newCluster" to tokens)
                clusterId = newCluster
            }

            processed.add(
                SocialPostEntity(
                    id = item.id,
                    authorHandle = item.authorHandle,
                    authorDisplayName = item.authorDisplayName,
                    authorFollowers = item.authorFollowers,
                    isVerifiedCreator = item.isVerifiedCreator,
                    authorAccountAgeDays = item.authorAccountAgeDays,
                    rawText = item.text,
                    detectedLanguage = lang,
                    extractedSymbol = symbol,
                    sentiment = sentiment,
                    sentimentConfidence = confidence,
                    extractedEntryPrice = entry,
                    extractedTargetPrice = tp,
                    extractedStopPrice = sl,
                    extractedTimeframe = timeframe,
                    isDuplicateOrSpam = isDup,
                    duplicateClusterId = clusterId,
                    sourceLabel = item.sourceLabel,
                    createdAtMs = item.createdAtMs
                )
            )
        }
        return processed.sortedByDescending { it.createdAtMs }
    }

    fun processRawPosts(inputs: List<RawPost>): List<SocialPostEntity> {
        val sorted = inputs.sortedWith(
            compareByDescending<RawPost> { it.source.initialTrustWeight }
                .thenBy { it.createdAtMs }
        )
        val processed = mutableListOf<SocialPostEntity>()
        val seenClusters = mutableListOf<Pair<String, Set<String>>>()
        val seenUrls = HashSet<String>()

        for (item in sorted) {
            val lang = detectLanguage(item.text)
            val symbol = extractSymbol(item.text)
            val (sentiment, confidence) = if (item.isTrendingOnly) {
                "NEUTRAL" to 0.50
            } else {
                val (classified, conf) = classifySentiment(item.text)
                if (classified == "NEUTRAL" && item.sourceSentimentHint != null) {
                    item.sourceSentimentHint to 0.68
                } else {
                    classified to conf
                }
            }
            val (tp, sl) = if (item.isTrendingOnly) (null to null) else extractPrices(item.text)
            val entry = if (item.isTrendingOnly) null else extractEntryPrice(item.text)
            val timeframe = extractTimeframe(item.text)

            val normUrl = item.postUrl?.trim()?.lowercase()?.substringBefore("?")?.trimEnd('/')
            val tokens = normalizeTokens(item.text)
            var isDup = false
            var clusterId: String? = null

            if (!normUrl.isNullOrBlank() && !seenUrls.add(normUrl)) {
                isDup = true
                clusterId = "url_${normUrl.hashCode()}"
            }

            if (!isDup) {
                for ((existingKey, existingTokens) in seenClusters) {
                    if (jaccardSimilarity(tokens, existingTokens) >= 0.72) {
                        isDup = true
                        clusterId = existingKey.substringAfter("|")
                        break
                    }
                }
            }

            if (!isDup) {
                val newCluster = "cl_${symbol}_${processed.size}"
                seenClusters.add("$symbol|$newCluster" to tokens)
                clusterId = newCluster
            }

            processed.add(
                SocialPostEntity(
                    id = item.id,
                    authorHandle = item.authorId,
                    authorDisplayName = item.authorName,
                    authorFollowers = item.authorFollowers,
                    isVerifiedCreator = item.isVerifiedAuthor,
                    authorAccountAgeDays = item.authorAccountAgeDays,
                    rawText = item.text,
                    detectedLanguage = lang,
                    extractedSymbol = symbol,
                    sentiment = sentiment,
                    sentimentConfidence = confidence,
                    extractedEntryPrice = entry,
                    extractedTargetPrice = tp,
                    extractedStopPrice = sl,
                    extractedTimeframe = timeframe,
                    isDuplicateOrSpam = isDup,
                    duplicateClusterId = clusterId,
                    sourceLabel = item.source.labelAr,
                    sourceId = item.source.name,
                    postUrl = item.postUrl,
                    engagementCount = item.engagementCount,
                    isTrendingOnly = item.isTrendingOnly,
                    initialTrustWeight = item.source.initialTrustWeight,
                    createdAtMs = item.createdAtMs
                )
            )
        }
        return processed.sortedByDescending { it.createdAtMs }
    }

    fun toTrackedCall(
        post: SocialPostEntity,
        binancePriceAtPostTime: Double?,
        expiryDurationMs: Long = 24L * 60L * 60L * 1000L
    ): TrackedCall? {
        if (post.isDuplicateOrSpam) return null
        val direction = when (post.sentiment) {
            "BULLISH" -> "LONG"
            "BEARISH" -> "SHORT"
            else -> return null
        }
        val tp = post.extractedTargetPrice ?: return null
        val sl = post.extractedStopPrice ?: return null
        val entry = post.extractedEntryPrice ?: binancePriceAtPostTime ?: return null
        if (entry <= 0.0 || tp <= 0.0 || sl <= 0.0) return null

        val isValidGeometry = if (direction == "LONG") {
            tp > entry && sl < entry
        } else {
            tp < entry && sl > entry
        }
        if (!isValidGeometry) return null

        return TrackedCall(
            id = "tc_${post.id}",
            creatorId = post.authorHandle,
            symbol = post.extractedSymbol,
            direction = direction,
            entryPrice = entry,
            tp = tp,
            sl = sl,
            postedAt = post.createdAtMs,
            expiresAt = post.createdAtMs + expiryDurationMs.coerceAtLeast(60_000L),
            status = TrackedCallStatus.OPEN.name,
            resolvedAt = null,
            resolvedPrice = null
        )
    }

    fun detectLanguage(text: String): String {
        var arabicChars = 0
        var latinChars = 0
        for (ch in text) {
            when (ch) {
                in '\u0600'..'\u06FF', in '\u0750'..'\u077F' -> arabicChars++
                in 'A'..'Z', in 'a'..'z' -> latinChars++
            }
        }
        return when {
            arabicChars > 4 && latinChars > 12 -> "mixed"
            arabicChars >= latinChars -> "ar"
            else -> "en"
        }
    }

    fun extractSymbol(text: String): String {
        val lower = text.lowercase()
        // 1. Prioritize explicit $CASHTAG matches against live Binance Futures symbols
        val cashtagRegex = Regex("""\$([a-z0-9]{2,10})(?:/usdt|usdt)?\b""")
        for (match in cashtagRegex.findAll(lower)) {
            val base = match.groupValues[1].uppercase()
            val candidateSym = if (base.endsWith("USDT")) base else "${base}USDT"
            if (candidateSym in dynamicBinanceSymbols) {
                return candidateSym
            }
        }

        // 2. Explicit TICKER or TICKER/USDT match against supported aliases & dynamic Binance symbols
        val explicitRegex = Regex("(?:\\$|\\b)([a-z0-9]{2,10})(?:/usdt|usdt)?\\b")
        val matches = explicitRegex.findAll(lower).map { it.groupValues[1] }.toList()
        for (token in matches) {
            val matchedCoin = supportedCoins.firstOrNull { coin ->
                coin.aliases.any { it == token || it == "${token}usdt" }
            }
            if (matchedCoin != null) return matchedCoin.symbol

            val upperToken = token.uppercase()
            val candidateSym = if (upperToken.endsWith("USDT")) upperToken else "${upperToken}USDT"
            if (candidateSym in dynamicBinanceSymbols) return candidateSym
        }
        // 3. Fallback alias substring scan (for Arabic coin names)
        for (coin in supportedCoins) {
            if (coin.aliases.any { alias ->
                    if (alias.any { it in '\u0600'..'\u06FF' }) {
                        lower.contains(alias)
                    } else {
                        Regex("\\b${Regex.escape(alias)}\\b").containsMatchIn(lower)
                    }
                }
            ) {
                return coin.symbol
            }
        }
        return "BTCUSDT"
    }

    fun classifySentiment(text: String): Pair<String, Double> {
        val lower = text.lowercase()
        var bullScore = 0.0
        var bearScore = 0.0

        for (term in bullishTerms) {
            val idx = lower.indexOf(term)
            if (idx >= 0) {
                val prefix = lower.substring((idx - 16).coerceAtLeast(0), idx)
                val negated = negationTerms.any { prefix.contains(it) }
                if (negated) bearScore += 1.1 else bullScore += 1.2
            }
        }
        for (term in bearishTerms) {
            val idx = lower.indexOf(term)
            if (idx >= 0) {
                val prefix = lower.substring((idx - 16).coerceAtLeast(0), idx)
                val negated = negationTerms.any { prefix.contains(it) }
                if (negated) bullScore += 1.0 else bearScore += 1.25
            }
        }

        val total = bullScore + bearScore
        if (total < 0.5) return "NEUTRAL" to 0.52

        val diff = abs(bullScore - bearScore)
        val confidence = (0.55 + (diff / (total + 1.5)) * 0.42).coerceIn(0.50, 0.96)
        return when {
            bullScore > bearScore * 1.15 -> "BULLISH" to confidence
            bearScore > bullScore * 1.15 -> "BEARISH" to confidence
            else -> "NEUTRAL" to 0.54
        }
    }

    fun extractPrices(text: String): Pair<Double?, Double?> {
        val tpRegex = Regex("(?:tp\\d*|target|هدف|الهدف)\\s*[:=]?\\s*\\$?(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
        val slRegex = Regex("(?:sl|stop|وقف|الوقف)\\s*[:=]?\\s*\\$?(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
        val tp = tpRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val sl = slRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        return tp to sl
    }

    fun extractEntryPrice(text: String): Double? {
        val entryRegex = Regex("(?:entry|دخول|سعر الدخول|من سعر)\\s*[:=]?\\s*\\$?(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
        return entryRegex.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    fun extractTimeframe(text: String): String? {
        val regex = Regex("\\b(5m|15m|30m|1h|4h|1d|15 دقيقة|ساعة|4 ساعات)\\b", RegexOption.IGNORE_CASE)
        return regex.find(text)?.groupValues?.getOrNull(1)
    }

    private fun normalizeTokens(text: String): Set<String> {
        return text.lowercase()
            .replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }
}
