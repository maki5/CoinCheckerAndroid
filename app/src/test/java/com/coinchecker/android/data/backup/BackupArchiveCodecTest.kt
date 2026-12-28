package com.coinchecker.android.data.backup

import com.coinchecker.android.data.local.COIN_DATABASE_VERSION
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.ImageFeatureEntity
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupArchiveCodecTest {
    @Test
    fun `round trip preserves collection relationships settings and sequences`() {
        val snapshot = validSnapshot()
        val output = ByteArrayOutputStream()

        BackupArchiveCodec.write(snapshot, output)
        val restored = BackupArchiveCodec.read(ByteArrayInputStream(output.toByteArray()))

        assertEquals(snapshot.createdAt, restored.createdAt)
        assertEquals(snapshot.databaseVersion, restored.databaseVersion)
        assertEquals(snapshot.languageTag, restored.languageTag)
        assertEquals(snapshot.similarityThresholdPercent, restored.similarityThresholdPercent)
        assertEquals(snapshot.coins, restored.coins)
        assertEquals(snapshot.images.map { it.fileIndex }, restored.images.map { it.fileIndex })
        assertEquals(snapshot.images.map { it.entity }, restored.images.map { it.entity })
        assertEquals(snapshot.matchEdges, restored.matchEdges)
        assertEquals(snapshot.sequences, restored.sequences)
        assertEquals(1, restored.features.size)
        assertArrayEquals(
            snapshot.features.single().keypointsBlob,
            restored.features.single().keypointsBlob,
        )
        assertArrayEquals(
            snapshot.features.single().descriptorBytes,
            restored.features.single().descriptorBytes,
        )
        assertEquals(snapshot.files.map { it.originalName }, restored.files.map { it.originalName })
        assertArrayEquals(snapshot.files.first().checksum, restored.files.first().checksum)
        assertArrayEquals(snapshot.files.last().checksum, restored.files.last().checksum)
    }

    @Test
    fun `blank and duplicate titles are preserved`() {
        val snapshot = validSnapshot().copy(
            coins = listOf(
                CoinEntity(id = 1, title = "", createdAt = 1),
                CoinEntity(id = 2, title = "coin", createdAt = 2),
                CoinEntity(id = 3, title = "Coin", createdAt = 3),
            ),
        )
        val output = ByteArrayOutputStream()

        BackupArchiveCodec.write(snapshot, output)
        val restored = BackupArchiveCodec.read(ByteArrayInputStream(output.toByteArray()))

        assertEquals(snapshot.coins, restored.coins)
    }

    @Test
    fun `schema 7 backups remain supported`() {
        val snapshot = validSnapshot().copy(databaseVersion = 7)
        val output = ByteArrayOutputStream()

        BackupArchiveCodec.write(snapshot, output)
        val restored = BackupArchiveCodec.read(ByteArrayInputStream(output.toByteArray()))

        assertEquals(7, restored.databaseVersion)
    }

    @Test
    fun `unsafe photo names are rejected`() {
        val base = validSnapshot()
        val snapshot = base.copy(
            files = listOf(base.files.first().copy(originalName = "../secret.jpg")),
            images = listOf(
                base.images.first().copy(
                    entity = base.images.first().entity.copy(fileName = "../secret.jpg"),
                ),
            ),
            matchEdges = emptyList(),
            features = emptyList(),
            sequences = emptyList(),
        )

        assertThrows(BackupFormatException::class.java) { snapshot.validate() }
    }

    @Test
    fun `unsupported database versions are not silently accepted`() {
        val snapshot = validSnapshot().copy(databaseVersion = COIN_DATABASE_VERSION + 1)

        assertThrows(BackupUnsupportedException::class.java) {
            BackupArchiveCodec.write(snapshot, ByteArrayOutputStream())
        }
    }

    @Test
    fun `trailing manifest data is rejected`() {
        val output = ByteArrayOutputStream()
        BackupArchiveCodec.write(validSnapshot(), output)
        val malformed = output.toByteArray() + byteArrayOf(1)

        assertThrows(BackupFormatException::class.java) {
            BackupArchiveCodec.read(ByteArrayInputStream(malformed))
        }
    }

    private fun validSnapshot(): CoinBackupSnapshot {
        val checksum = ByteArray(CoinBackupSnapshot.CHECKSUM_BYTES) { it.toByte() }
        return CoinBackupSnapshot(
            createdAt = 123L,
            databaseVersion = COIN_DATABASE_VERSION,
            languageTag = "ro",
            similarityThresholdPercent = 65,
            coins = listOf(
                CoinEntity(id = 1, title = "Coin", createdAt = 10),
                CoinEntity(id = 2, title = "Other", createdAt = 20),
            ),
            files = listOf(
                BackupFile("coin_one.jpg", sizeBytes = 4, checksum = checksum),
                BackupFile("coin_two.jpg", sizeBytes = 4, checksum = checksum.reversedArray()),
            ),
            images = listOf(
                BackupImage(
                    CoinImageEntity(
                        id = 11,
                        coinId = 1,
                        fileName = "coin_one.jpg",
                        width = 100,
                        height = 80,
                        createdAt = 11,
                        visualGroupId = null,
                    ),
                    fileIndex = 0,
                ),
                BackupImage(
                    CoinImageEntity(
                        id = 12,
                        coinId = 2,
                        fileName = "coin_two.jpg",
                        width = 90,
                        height = 70,
                        createdAt = 12,
                        visualGroupId = 11,
                    ),
                    fileIndex = 1,
                ),
            ),
            matchEdges = listOf(
                VisualMatchEdgeEntity(
                    sourceImageId = 11,
                    targetImageId = 12,
                    score = 0.75f,
                    method = "test",
                    createdAt = 13,
                ),
            ),
            features = listOf(
                ImageFeatureEntity(
                    imageId = 11,
                    algorithmVersion = 1,
                    imageWidth = 100,
                    imageHeight = 80,
                    keypointsBlob = byteArrayOf(1, 2),
                    descriptorBytes = byteArrayOf(3, 4),
                    descriptorRows = 1,
                    descriptorCols = 2,
                    perceptualHash = 99L,
                    updatedAt = 14,
                ),
            ),
            sequences = listOf(
                BackupSequence("coins", 50),
                BackupSequence("coin_images", 60),
            ),
        )
    }
}
