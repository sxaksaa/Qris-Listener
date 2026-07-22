package com.aksaxiterz.qrislistener.listener

data class ParsedPayment(val amount: Long?, val classification: String)

object PaymentParser {
    private val rejected = listOf("gagal", "dibatalkan", "batal", "expired", "kedaluwarsa", "diproses", "pending")
    private val titlePattern = Regex(
        "^Pembayaran QRIS (?:statis|dinamis) diterima$",
        RegexOption.IGNORE_CASE,
    )
    private val textPattern = Regex(
        "^Rp\\s*([0-9]{1,3}(?:[.,][0-9]{3})+|[0-9]+)\\s+di\\s+(.+?)\\.?$",
        RegexOption.IGNORE_CASE,
    )

    fun canonicalText(primaryText: String?, bigText: String?): String {
        val candidates = sequenceOf(primaryText, bigText)
            .filterNotNull()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .toList()

        return candidates.firstOrNull(textPattern::matches)
            ?: candidates.firstOrNull()
            ?: ""
    }

    fun parse(title: String, text: String): ParsedPayment {
        val cleanTitle = title.trim()
        val cleanText = text.trim()
        val combined = "$cleanTitle $cleanText".lowercase()
        val textMatch = textPattern.matchEntire(cleanText)
        val amount = textMatch
            ?.groupValues
            ?.getOrNull(1)
            ?.replace(".", "")
            ?.replace(",", "")
            ?.toLongOrNull()
        val classification = when {
            rejected.any(combined::contains) -> "rejected"
            titlePattern.matches(cleanTitle) && textMatch != null && amount in 1L..10_000_000L -> "success"
            else -> "observed"
        }

        return ParsedPayment(amount, classification)
    }
}
