package com.coinchecker.android.ui.main

enum class CollectionViewMode {
    ALL,
    UNIQUE,
    SIMILAR,
    ;

    companion object {
        /** Alias for callers that use duplicate-oriented terminology. */
        val DUPLICATES: CollectionViewMode get() = SIMILAR
    }
}

typealias CollectionView = CollectionViewMode
typealias CollectionFilter = CollectionViewMode
