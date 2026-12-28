package com.coinchecker.android.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoinCollectionTest {
    @Test
    fun `query matches title and photo file names without other metadata`() {
        val coin = coinWithImages(
            id = 1,
            title = "Weekend coin",
            imageIds = listOf(11),
        )

        assertTrue(coinMatchesQuery(coin, "weekend"))
        assertTrue(coinMatchesQuery(coin, "IMAGE_11"))
        assertFalse(coinMatchesQuery(coin, "Germany"))
        assertTrue(coinMatchesQuery(coin, "  "))
    }

    @Test
    fun `entries sharing a visual group produce duplicate candidates`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11), groupId = 100)
        val second = coinWithImages(id = 2, imageIds = listOf(21), groupId = 100)

        val candidates = findVisualDuplicateCandidates(listOf(first, second))

        assertEquals(1, candidates.size)
        assertEquals("VISUAL_GROUP", candidates.single().method)
        assertEquals("11:21", candidates.single().pairKey)
        assertEquals(1, first.coin.id)
        assertEquals(2, second.coin.id)
    }

    @Test
    fun `images attached to one entry produce duplicate candidates`() {
        val entry = coinWithImages(id = 1, imageIds = listOf(11, 12), groupId = 100)

        val candidates = findVisualDuplicateCandidates(listOf(entry))

        assertEquals(1, candidates.size)
        assertEquals("11:12", candidates.single().pairKey)
        assertEquals(1, candidates.single().sourceCoin.coin.id)
        assertEquals(1, candidates.single().targetCoin.coin.id)
    }

    @Test
    fun `multiple photos within one entry are grouped without a visual group id`() {
        val entry = coinWithImages(id = 1, imageIds = listOf(11, 12))

        val groups = findVisualGroups(listOf(entry))
        val candidates = findVisualDuplicateCandidates(listOf(entry))

        assertEquals(1, groups.size)
        assertEquals(listOf(11L, 12L), groups.single().images.map { it.id })
        assertEquals(1, candidates.size)
        assertEquals("COIN_PHOTOS", candidates.single().method)
        assertTrue(uniqueCoinsByVisualGroup(listOf(entry)).isEmpty())
    }

    @Test
    fun `entries without a shared visual group produce no candidates`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11), groupId = 100)
        val second = coinWithImages(id = 2, imageIds = listOf(21), groupId = 200)
        val third = coinWithImages(id = 3, imageIds = listOf(31))

        assertTrue(findVisualDuplicateCandidates(listOf(first, second, third)).isEmpty())
    }

    @Test
    fun `grouped entries are excluded from unique view`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11, 12), groupId = 100)
        val second = coinWithImages(id = 2, imageIds = listOf(21), groupId = 100)
        val other = coinWithImages(id = 3, imageIds = listOf(31), groupId = 200)

        val groups = findVisualGroups(listOf(first, second, other))
        val unique = uniqueCoinsByVisualGroup(listOf(first, second, other))

        assertEquals(1, groups.size)
        assertEquals(setOf(11L, 12L, 21L), groups.single().images.map { it.id }.toSet())
        assertEquals(listOf(3L), unique.map { it.coin.id })
    }

    @Test
    fun `stored match edges form a group without shared visual ids`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11))
        val second = coinWithImages(id = 2, imageIds = listOf(21))
        val candidate = CoinDuplicateCandidate(
            sourceCoin = first,
            sourceImage = first.images.single(),
            targetCoin = second,
            targetImage = second.images.single(),
            score = 0.75f,
            method = "ORB_RANSAC",
        )

        val groups = findVisualGroups(listOf(first, second), listOf(candidate))

        assertEquals(1, groups.size)
        assertEquals(0.75f, groups.single().score)
        assertEquals("ORB_RANSAC", groups.single().method)
        assertTrue(uniqueCoinsByVisualGroup(listOf(first, second), listOf(candidate)).isEmpty())
    }

    @Test
    fun `entries without photo groups remain separate in unique view`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11))
        val second = coinWithImages(id = 2, imageIds = listOf(21))

        val unique = uniqueCoinsByVisualGroup(listOf(first, second))

        assertEquals(2, unique.size)
        assertEquals(setOf(1L, 2L), unique.map { it.coin.id }.toSet())
    }

    @Test
    fun `summary counts saved entries and unique identities independently`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11), groupId = 100)
        val duplicate = coinWithImages(id = 2, imageIds = listOf(21), groupId = 100)
        val other = coinWithImages(id = 3, imageIds = listOf(31))

        val summary = summarizeCoinCollection(listOf(first, duplicate, other))

        assertEquals(3, summary.totalCoinCount)
        assertEquals(2, summary.uniqueTokenCount)
    }

    @Test
    fun `summary counts multiple photos within one entry as one identity`() {
        val entry = coinWithImages(id = 1, imageIds = listOf(11, 12))

        val summary = summarizeCoinCollection(listOf(entry))

        assertEquals(1, summary.totalCoinCount)
        assertEquals(1, summary.uniqueTokenCount)
    }

    @Test
    fun `summary applies stored match edges to unique identity count`() {
        val first = coinWithImages(id = 1, imageIds = listOf(11))
        val second = coinWithImages(id = 2, imageIds = listOf(21))
        val candidate = CoinDuplicateCandidate(
            sourceCoin = first,
            sourceImage = first.images.single(),
            targetCoin = second,
            targetImage = second.images.single(),
            score = 0.75f,
            method = "ORB_RANSAC",
        )

        val summary = summarizeCoinCollection(listOf(first, second), listOf(candidate))

        assertEquals(2, summary.totalCoinCount)
        assertEquals(1, summary.uniqueTokenCount)
    }

    @Test
    fun `identity graph includes representatives whose visual group id is null`() {
        val summary = summarizeCoinIdentityGraph(
            coinIds = listOf(1, 2, 3),
            images = listOf(
                CoinIdentityImage(id = 100, coinId = 1),
                CoinIdentityImage(id = 101, coinId = 2, visualGroupId = 100),
                CoinIdentityImage(id = 102, coinId = 3, visualGroupId = 200),
            ),
        )

        assertEquals(3, summary.totalCoinCount)
        assertEquals(2, summary.uniqueTokenCount)
    }

    @Test
    fun `identity graph follows transitive visual groups and stored edges`() {
        val summary = summarizeCoinIdentityGraph(
            coinIds = listOf(1, 2, 3, 4),
            images = listOf(
                CoinIdentityImage(id = 11, coinId = 1, visualGroupId = 100),
                CoinIdentityImage(id = 21, coinId = 2, visualGroupId = 100),
                CoinIdentityImage(id = 31, coinId = 3, visualGroupId = 200),
                CoinIdentityImage(id = 41, coinId = 4),
            ),
            matchEdges = listOf(CoinIdentityLink(sourceCoinId = 2, targetCoinId = 3)),
        )

        assertEquals(4, summary.totalCoinCount)
        assertEquals(2, summary.uniqueTokenCount)
    }

    @Test
    fun `summary returns zero counts for an empty collection`() {
        val summary = summarizeCoinCollection(emptyList())

        assertEquals(0, summary.totalCoinCount)
        assertEquals(0, summary.uniqueTokenCount)
    }

    private fun coinWithImages(
        id: Long,
        title: String = "Coin $id",
        imageIds: List<Long>,
        groupId: Long? = null,
    ) = CoinWithImages(
        coin = Coin(id = id, title = title, createdAt = id),
        images = imageIds.map { imageId ->
            CoinImage(
                id = imageId,
                coinId = id,
                fileName = "image_$imageId.jpg",
                width = 1,
                height = 1,
                createdAt = id,
                visualGroupId = groupId,
            )
        },
    )
}
