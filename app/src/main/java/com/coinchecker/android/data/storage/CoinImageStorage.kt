package com.coinchecker.android.data.storage

import java.io.File

const val CAMERA_CAPTURE_PREFIX = "coin_capture_"

data class StoredCoinImage(
    val fileName: String,
    val width: Int,
    val height: Int,
)

class CoinImageStorageException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

interface CoinImageStorage {
    suspend fun save(imageUri: String): StoredCoinImage
    suspend fun delete(fileName: String)
    suspend fun deleteTemporary(imageUri: String) {}
    fun fileFor(fileName: String): File
}
