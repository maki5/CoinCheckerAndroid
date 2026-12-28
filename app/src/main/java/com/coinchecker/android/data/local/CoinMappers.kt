package com.coinchecker.android.data.local

import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage

fun CoinEntity.toDomain(): Coin = Coin(
    id = id,
    title = title,
    createdAt = createdAt,
)

fun CoinImageEntity.toDomain(): CoinImage = CoinImage(
    id = id,
    coinId = coinId,
    fileName = fileName,
    width = width,
    height = height,
    createdAt = createdAt,
    visualGroupId = visualGroupId,
)
