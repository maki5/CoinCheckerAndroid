package com.coinchecker.android.domain

import java.text.Normalizer

data class CoinIdentity(
    val denomination: String,
    val currency: String,
    val country: String,
    val variant: String = "",
    val notes: String = "",
) {
    val identityKey: String
        get() = listOf(denomination, currency, country, variant)
            .joinToString(separator = "|") { value ->
                val normalized = Normalizer.normalize(
                    value.trim().lowercase(),
                    Normalizer.Form.NFC,
                )
                "${normalized.length}:$normalized"
            }

    fun validated(): CoinIdentity {
        require(denomination.isNotBlank()) { "Denomination is required" }
        require(currency.isNotBlank()) { "Currency is required" }
        require(country.isNotBlank()) { "Country or national design is required" }

        return copy(
            denomination = denomination.trim(),
            currency = currency.trim().uppercase(),
            country = country.trim(),
            variant = variant.trim(),
            notes = notes.trim(),
        )
    }

    companion object {
        fun create(
            denomination: String,
            currency: String,
            country: String,
            variant: String = "",
            notes: String = "",
        ): CoinIdentity = CoinIdentity(
            denomination = denomination,
            currency = currency,
            country = country,
            variant = variant,
            notes = notes,
        ).validated()
    }
}
