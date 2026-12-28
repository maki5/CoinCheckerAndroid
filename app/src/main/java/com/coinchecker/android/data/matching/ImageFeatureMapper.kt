package com.coinchecker.android.data.matching

import com.coinchecker.android.data.local.ImageFeatureEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Maps the plain matcher model to and from its Room representation. */
object ImageFeatureMapper {
    const val ALGORITHM_VERSION = 2

    fun toEntity(
        features: ExtractedImageFeatures,
        imageId: Long,
        updatedAt: Long,
    ): ImageFeatureEntity = ImageFeatureEntity(
        imageId = imageId,
        algorithmVersion = ALGORITHM_VERSION,
        imageWidth = features.imageWidth,
        imageHeight = features.imageHeight,
        keypointsBlob = encodeKeypoints(features.keypoints),
        descriptorBytes = features.descriptorBytes,
        descriptorRows = features.descriptorRows,
        descriptorCols = features.descriptorCols,
        perceptualHash = features.perceptualHash,
        updatedAt = updatedAt,
    )

    fun toFeatures(entity: ImageFeatureEntity): ExtractedImageFeatures {
        val features = ExtractedImageFeatures(
            imageWidth = entity.imageWidth,
            imageHeight = entity.imageHeight,
            keypoints = decodeKeypoints(entity.keypointsBlob),
            descriptorBytes = entity.descriptorBytes,
            descriptorRows = entity.descriptorRows,
            descriptorCols = entity.descriptorCols,
            perceptualHash = entity.perceptualHash,
        )
        val expectedDescriptorBytes = features.descriptorRows.toLong() * features.descriptorCols.toLong()
        if (features.descriptorRows < 0 || features.descriptorCols < 0 ||
            expectedDescriptorBytes != features.descriptorBytes.size.toLong()
        ) {
            throw ImageMatchingException("Invalid cached ORB descriptor dimensions")
        }
        return features
    }

    private fun encodeKeypoints(keypoints: List<OrbKeypoint>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeInt(keypoints.size)
            keypoints.forEach { point ->
                output.writeFloat(point.x)
                output.writeFloat(point.y)
                output.writeFloat(point.size)
                output.writeFloat(point.angle)
                output.writeFloat(point.response)
                output.writeInt(point.octave)
            }
        }
        return bytes.toByteArray()
    }

    private fun decodeKeypoints(bytes: ByteArray): List<OrbKeypoint> = try {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val count = input.readInt()
            require(count >= 0 && count <= MAX_KEYPOINTS) { "Invalid keypoint count: $count" }
            List(count) {
                OrbKeypoint(
                    x = input.readFloat(),
                    y = input.readFloat(),
                    size = input.readFloat(),
                    angle = input.readFloat(),
                    response = input.readFloat(),
                    octave = input.readInt(),
                )
            }
        }
    } catch (exception: IOException) {
        throw ImageMatchingException("Could not read cached ORB keypoints", exception)
    } catch (exception: IllegalArgumentException) {
        throw ImageMatchingException("Invalid cached ORB keypoints", exception)
    }

    private const val MAX_KEYPOINTS = 100_000
}
