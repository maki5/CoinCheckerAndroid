package com.coinchecker.android.data.backup

import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.ImageFeatureEntity
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/** Versioned, dependency-free manifest codec used inside a backup ZIP archive. */
object BackupArchiveCodec {
    private const val MAGIC = 0x43434231 // CCB1
    private const val MAX_COLLECTION_SIZE = 100_000
    private const val MAX_STRING_BYTES = 1024 * 1024
    private const val MAX_BLOB_BYTES = 16 * 1024 * 1024

    fun write(snapshot: CoinBackupSnapshot, output: OutputStream) {
        snapshot.validate()
        val data = DataOutputStream(BufferedOutputStream(output))
        data.writeInt(MAGIC)
        data.writeInt(COIN_BACKUP_FORMAT_VERSION)
        data.writeInt(snapshot.databaseVersion)
        data.writeLong(snapshot.createdAt)
        writeString(data, snapshot.languageTag)
        data.writeInt(snapshot.similarityThresholdPercent)

        data.writeInt(snapshot.coins.size)
        snapshot.coins.forEach { coin ->
            data.writeLong(coin.id)
            writeString(data, coin.title)
            data.writeLong(coin.createdAt)
        }

        data.writeInt(snapshot.files.size)
        snapshot.files.forEach { file ->
            writeString(data, file.originalName)
            data.writeLong(file.sizeBytes)
            writeByteArray(data, file.checksum, CoinBackupSnapshot.CHECKSUM_BYTES)
        }

        data.writeInt(snapshot.images.size)
        snapshot.images.forEach { backupImage ->
            val image = backupImage.entity
            data.writeLong(image.id)
            data.writeLong(image.coinId)
            writeString(data, image.fileName)
            data.writeInt(image.width)
            data.writeInt(image.height)
            data.writeLong(image.createdAt)
            data.writeBoolean(image.visualGroupId != null)
            if (image.visualGroupId != null) data.writeLong(image.visualGroupId)
            data.writeInt(backupImage.fileIndex)
        }

        data.writeInt(snapshot.matchEdges.size)
        snapshot.matchEdges.forEach { edge ->
            data.writeLong(edge.sourceImageId)
            data.writeLong(edge.targetImageId)
            data.writeFloat(edge.score)
            writeString(data, edge.method)
            data.writeLong(edge.createdAt)
        }

        data.writeInt(snapshot.features.size)
        snapshot.features.forEach { feature ->
            data.writeLong(feature.imageId)
            data.writeInt(feature.algorithmVersion)
            data.writeInt(feature.imageWidth)
            data.writeInt(feature.imageHeight)
            writeByteArray(data, feature.keypointsBlob, MAX_BLOB_BYTES)
            writeByteArray(data, feature.descriptorBytes, MAX_BLOB_BYTES)
            data.writeInt(feature.descriptorRows)
            data.writeInt(feature.descriptorCols)
            data.writeLong(feature.perceptualHash)
            data.writeLong(feature.updatedAt)
        }

        data.writeInt(snapshot.sequences.size)
        snapshot.sequences.forEach { sequence ->
            writeString(data, sequence.name)
            data.writeLong(sequence.value)
        }
        data.flush()
    }

    fun read(input: InputStream): CoinBackupSnapshot {
        try {
            val data = DataInputStream(BufferedInputStream(input))
            if (data.readInt() != MAGIC) {
                throw BackupFormatException("This is not a CoinChecker backup manifest")
            }
            val formatVersion = data.readInt()
            if (formatVersion != COIN_BACKUP_FORMAT_VERSION) {
                throw BackupUnsupportedException("Unsupported backup format version $formatVersion")
            }
            val snapshot = CoinBackupSnapshot(
                databaseVersion = data.readInt(),
                createdAt = data.readLong(),
                languageTag = readString(data),
                similarityThresholdPercent = data.readInt(),
            )
            val coins = readList(data, MAX_COLLECTION_SIZE) { readCoin(data) }
            val files = readList(data, MAX_COLLECTION_SIZE) { readFile(data) }
            val images = readList(data, MAX_COLLECTION_SIZE) { readImage(data) }
            val matchEdges = readList(data, MAX_COLLECTION_SIZE) { readMatchEdge(data) }
            val features = readList(data, MAX_COLLECTION_SIZE) { readFeature(data) }
            val sequences = readList(data, 2) { readSequence(data) }
            if (data.read() != -1) {
                throw BackupFormatException("Backup manifest contains trailing data")
            }
            return snapshot.copy(
                coins = coins,
                files = files,
                images = images,
                matchEdges = matchEdges,
                features = features,
                sequences = sequences,
            ).also { it.validate() }
        } catch (exception: BackupException) {
            throw exception
        } catch (exception: EOFException) {
            throw BackupFormatException("Backup manifest is incomplete", exception)
        } catch (exception: IOException) {
            throw BackupFormatException("Backup manifest could not be read", exception)
        } catch (exception: IllegalArgumentException) {
            throw BackupFormatException("Backup manifest contains invalid values", exception)
        }
    }

    private fun readCoin(data: DataInputStream): CoinEntity = CoinEntity(
        id = data.readLong(),
        title = readString(data),
        createdAt = data.readLong(),
    )

    private fun readFile(data: DataInputStream): BackupFile = BackupFile(
        originalName = readString(data),
        sizeBytes = data.readLong(),
        checksum = readByteArray(data, CoinBackupSnapshot.CHECKSUM_BYTES),
    )

    private fun readImage(data: DataInputStream): BackupImage {
        val id = data.readLong()
        val coinId = data.readLong()
        val fileName = readString(data)
        val width = data.readInt()
        val height = data.readInt()
        val createdAt = data.readLong()
        val hasVisualGroup = data.readBoolean()
        val visualGroupId = if (hasVisualGroup) data.readLong() else null
        val fileIndex = data.readInt()
        return BackupImage(
            entity = CoinImageEntity(
                id = id,
                coinId = coinId,
                fileName = fileName,
                width = width,
                height = height,
                createdAt = createdAt,
                visualGroupId = visualGroupId,
            ),
            fileIndex = fileIndex,
        )
    }

    private fun readMatchEdge(data: DataInputStream): VisualMatchEdgeEntity {
        val sourceImageId = data.readLong()
        val targetImageId = data.readLong()
        val score = data.readFloat().let { score ->
            if (!score.isFinite()) throw BackupFormatException("Backup contains an invalid match score")
            score
        }
        return VisualMatchEdgeEntity(
            sourceImageId = sourceImageId,
            targetImageId = targetImageId,
            score = score,
            method = readString(data),
            createdAt = data.readLong(),
        )
    }

    private fun readFeature(data: DataInputStream): ImageFeatureEntity = ImageFeatureEntity(
        imageId = data.readLong(),
        algorithmVersion = data.readInt(),
        imageWidth = data.readInt(),
        imageHeight = data.readInt(),
        keypointsBlob = readByteArray(data, MAX_BLOB_BYTES),
        descriptorBytes = readByteArray(data, MAX_BLOB_BYTES),
        descriptorRows = data.readInt(),
        descriptorCols = data.readInt(),
        perceptualHash = data.readLong(),
        updatedAt = data.readLong(),
    )

    private fun readSequence(data: DataInputStream): BackupSequence = BackupSequence(
        name = readString(data),
        value = data.readLong(),
    )

    private fun <T> readList(
        data: DataInputStream,
        maximumSize: Int,
        reader: () -> T,
    ): List<T> {
        val size = data.readInt()
        if (size < 0 || size > maximumSize) {
            throw BackupFormatException("Backup manifest contains an invalid item count")
        }
        return List(size) { reader() }
    }

    private fun writeString(data: DataOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_STRING_BYTES) {
            throw BackupFormatException("Backup text value is too large")
        }
        data.writeInt(bytes.size)
        data.write(bytes)
    }

    private fun readString(data: DataInputStream): String =
        String(readByteArray(data, MAX_STRING_BYTES), StandardCharsets.UTF_8)

    private fun writeByteArray(
        data: DataOutputStream,
        value: ByteArray,
        maximumSize: Int,
    ) {
        if (value.size > maximumSize) {
            throw BackupFormatException("Backup binary value is too large")
        }
        data.writeInt(value.size)
        data.write(value)
    }

    private fun readByteArray(data: DataInputStream, maximumSize: Int): ByteArray {
        val size = data.readInt()
        if (size < 0 || size > maximumSize) {
            throw BackupFormatException("Backup binary value has an invalid size")
        }
        val bytes = ByteArray(size)
        data.readFully(bytes)
        return bytes
    }
}
