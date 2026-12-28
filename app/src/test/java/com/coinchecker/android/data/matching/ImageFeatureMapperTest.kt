package com.coinchecker.android.data.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageFeatureMapperTest {
    @Test
    fun featuresSurviveRoomMapping() {
        val keypoints = listOf(
            OrbKeypoint(1f, 2f, 3f, 4f, 5f, 6),
            OrbKeypoint(7f, 8f, 9f, 10f, 11f, 12),
        )
        val descriptors = ByteArray(64) { it.toByte() }
        val features = ExtractedImageFeatures(
            imageWidth = 640,
            imageHeight = 480,
            keypoints = keypoints,
            descriptorBytes = descriptors,
            descriptorRows = 2,
            descriptorCols = 32,
            perceptualHash = 123456789L,
        )

        val entity = ImageFeatureMapper.toEntity(features, imageId = 42L, updatedAt = 99L)
        val restored = ImageFeatureMapper.toFeatures(entity)

        assertEquals(42L, entity.imageId)
        assertEquals(ImageFeatureMapper.ALGORITHM_VERSION, entity.algorithmVersion)
        assertEquals(keypoints, restored.keypoints)
        assertTrue(descriptors.contentEquals(restored.descriptorBytes))
        assertEquals(features.descriptorRows, restored.descriptorRows)
        assertEquals(features.descriptorCols, restored.descriptorCols)
        assertEquals(features.perceptualHash, restored.perceptualHash)
    }

    @Test
    fun corruptDescriptorMetadataIsRejected() {
        val entity = ImageFeatureMapper.toEntity(
            ExtractedImageFeatures(
                imageWidth = 640,
                imageHeight = 480,
                keypoints = emptyList(),
                descriptorBytes = ByteArray(64),
                descriptorRows = 2,
                descriptorCols = 32,
                perceptualHash = 1L,
            ),
            imageId = 42L,
            updatedAt = 99L,
        ).copy(descriptorBytes = ByteArray(3))

        assertThrows(ImageMatchingException::class.java) {
            ImageFeatureMapper.toFeatures(entity)
        }
        Unit
    }
}
