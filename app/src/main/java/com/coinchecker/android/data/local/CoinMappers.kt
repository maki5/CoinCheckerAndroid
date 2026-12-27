package com.coinchecker.android.data.local

import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinIdentity
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinSide

fun CoinIdentity.toEntity(createdAt: Long): CoinEntity = CoinEntity(
    identityKey = identityKey,
    denomination = denomination,
    currency = currency,
    country = country,
    variant = variant,
    notes = notes,
    createdAt = createdAt,
)

fun CoinEntity.toDomain(): Coin = Coin(
    id = id,
    identity = CoinIdentity(
        denomination = denomination,
        currency = currency,
        country = country,
        variant = variant,
        notes = notes,
    ),
    createdAt = createdAt,
)

fun CoinImageEntity.toDomain(): CoinImage = CoinImage(
    id = id,
    coinId = coinId,
    fileName = fileName,
    side = CoinSide.fromWireValue(side),
    width = width,
    height = height,
    createdAt = createdAt,
)
