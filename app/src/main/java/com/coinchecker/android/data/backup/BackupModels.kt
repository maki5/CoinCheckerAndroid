package com.coinchecker.android.data.backup

import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.local.COIN_DATABASE_VERSION
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.ImageFeatureEntity
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import java.io.File
import java.util.Locale

const val COIN_BACKUP_FORMAT_VERSION = 1
const val COIN_BACKUP_MANIFEST_ENTRY = "manifest.bin"
const val COIN_BACKUP_IMAGE_ENTRY_PREFIX = "images/"

open class BackupException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class BackupFormatException(
    message: String,
    cause: Throwable? = null,
) : BackupException(message, cause)

class BackupUnsupportedException(
    message: String,
    cause: Throwable? = null,
) : BackupException(message, cause)

class BackupConflictException(
    message: String,
    cause: Throwable? = null,
) : BackupException(message, cause)

data class BackupFile(
    val originalName: String,
    val sizeBytes: Long,
    val checksum: ByteArray,
)

data class BackupImage(
    val entity: CoinImageEntity,
    val fileIndex: Int,
)

data class BackupSequence(
    val name: String,
    val value: Long,
)

data class CoinBackupSnapshot(
    val createdAt: Long = System.currentTimeMillis(),
    val databaseVersion: Int = COIN_DATABASE_VERSION,
    val languageTag: String = AppLanguage.Default.languageTag,
    val similarityThresholdPercent: Int = 40,
    val coins: List<CoinEntity> = emptyList(),
    val images: List<BackupImage> = emptyList(),
    val files: List<BackupFile> = emptyList(),
    val matchEdges: List<VisualMatchEdgeEntity> = emptyList(),
    val features: List<ImageFeatureEntity> = emptyList(),
    val sequences: List<BackupSequence> = emptyList(),
) {
    val summary: BackupSummary
        get() = BackupSummary(
            coinCount = coins.size,
            imageCount = images.size,
            fileCount = files.size,
            createdAt = createdAt,
        )

    fun validate() {
        if (databaseVersion != COIN_DATABASE_VERSION) {
            throw BackupUnsupportedException(
                "This backup uses database schema $databaseVersion; this app supports $COIN_DATABASE_VERSION",
            )
        }
        if (AppLanguage.values().none { it.languageTag == languageTag }) {
            throw BackupFormatException("Backup contains an unsupported language")
        }
        if (similarityThresholdPercent !in 0..100) {
            throw BackupFormatException("Backup contains an invalid matching threshold")
        }

        val coinIds = mutableSetOf<Long>()
        val titles = mutableSetOf<String>()
        coins.forEach { coin ->
            if (coin.id <= 0L) throw BackupFormatException("Backup contains an invalid coin ID")
            if (!coinIds.add(coin.id)) throw BackupFormatException("Backup contains duplicate coin IDs")
            if (coin.title.isBlank()) throw BackupFormatException("Backup contains a blank coin title")
            if (!titles.add(coin.title.lowercase(Locale.ROOT))) {
                throw BackupFormatException("Backup contains duplicate coin titles")
            }
        }

        val fileNames = mutableSetOf<String>()
        files.forEach { file ->
            if (!isValidBackupFileName(file.originalName)) {
                throw BackupFormatException("Backup contains an unsafe photo file name")
            }
            if (!fileNames.add(file.originalName)) {
                throw BackupFormatException("Backup contains duplicate photo files")
            }
            if (file.sizeBytes <= 0L || file.checksum.size != CHECKSUM_BYTES) {
                throw BackupFormatException("Backup contains invalid photo metadata")
            }
        }

        val imageIds = mutableSetOf<Long>()
        val referencedFiles = mutableSetOf<Int>()
        images.forEach { backupImage ->
            val image = backupImage.entity
            if (image.id <= 0L || !imageIds.add(image.id)) {
                throw BackupFormatException("Backup contains invalid or duplicate photo IDs")
            }
            if (image.coinId !in coinIds) {
                throw BackupFormatException("Backup contains a photo without its coin")
            }
            if (image.width <= 0 || image.height <= 0) {
                throw BackupFormatException("Backup contains invalid photo dimensions")
            }
            if (backupImage.fileIndex !in files.indices) {
                throw BackupFormatException("Backup contains an invalid photo reference")
            }
            if (files[backupImage.fileIndex].originalName != image.fileName) {
                throw BackupFormatException("Backup contains inconsistent photo metadata")
            }
            referencedFiles += backupImage.fileIndex
        }
        if (referencedFiles != files.indices.toSet()) {
            throw BackupFormatException("Backup contains an unreferenced photo file")
        }

        val matchEdges = matchEdges.associateBy { it.sourceImageId to it.targetImageId }
        if (matchEdges.size != this.matchEdges.size) {
            throw BackupFormatException("Backup contains duplicate visual-match edges")
        }
        this.matchEdges.forEach { edge ->
            if (edge.sourceImageId !in imageIds || edge.targetImageId !in imageIds) {
                throw BackupFormatException("Backup contains a visual-match edge without its photos")
            }
        }
        val featureImageIds = mutableSetOf<Long>()
        features.forEach { feature ->
            if (feature.imageId !in imageIds || !featureImageIds.add(feature.imageId)) {
                throw BackupFormatException("Backup contains invalid or duplicate image features")
            }
        }

        val sequenceNames = mutableSetOf<String>()
        sequences.forEach { sequence ->
            if (sequence.name !in setOf("coins", "coin_images") ||
                sequence.value < 0L ||
                !sequenceNames.add(sequence.name)
            ) {
                throw BackupFormatException("Backup contains invalid auto-increment metadata")
            }
        }
    }

    companion object {
        const val CHECKSUM_BYTES = 32
    }
}

data class BackupSummary(
    val coinCount: Int,
    val imageCount: Int,
    val fileCount: Int,
    val createdAt: Long,
)

data class BackupInspection(
    val summary: BackupSummary,
    val existingCoinCount: Int,
    val archiveChecksum: String = "",
    val hasExistingData: Boolean = existingCoinCount > 0,
)

enum class RestoreMode {
    /** Refuse to change anything when the app already contains collection data. */
    IF_EMPTY,
    /** Replace collection data only after the user has confirmed the conflict. */
    REPLACE,
}

private fun isValidBackupFileName(fileName: String): Boolean =
    fileName.isNotBlank() &&
        fileName != "." &&
        fileName != ".." &&
        !fileName.contains('/') &&
        !fileName.contains('\\') &&
        !fileName.contains('\u0000') &&
        File(fileName).name == fileName
