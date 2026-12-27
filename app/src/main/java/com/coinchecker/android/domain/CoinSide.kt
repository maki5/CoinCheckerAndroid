package com.coinchecker.android.domain

enum class CoinSide(val wireValue: String) {
    FRONT("front"),
    BACK("back"),
    ;

    companion object {
        fun fromWireValue(value: String): CoinSide = values().firstOrNull { it.wireValue == value }
            ?: throw IllegalArgumentException("Unknown coin side: $value")
    }
}
