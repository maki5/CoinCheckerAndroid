package com.coinchecker.android.domain

import java.util.Locale

/** A stored visual-match candidate between two images. */
data class CoinDuplicateCandidate(
    val sourceCoin: CoinWithImages,
    val sourceImage: CoinImage,
    val targetCoin: CoinWithImages,
    val targetImage: CoinImage,
    val score: Float,
    val method: String,
) {
    val coin: Coin
        get() = targetCoin.coin

    val image: CoinImage
        get() = targetImage

    val photoCount: Int
        get() = targetCoin.images.size

    val pairKey: String
        get() = listOf(sourceImage.id, targetImage.id).sorted().joinToString(":")
}

data class CoinVisualGroup(
    val images: List<CoinImage>,
    val coins: List<CoinWithImages>,
    val score: Float,
    val method: String,
) {
    val key: String
        get() = images.joinToString(":") { it.id.toString() }

    val representativeCoinId: Long
        get() = images.minByOrNull { it.id }?.coinId ?: coins.first().coin.id
}

fun coinMatchesQuery(coinWithImages: CoinWithImages, query: String): Boolean {
    val needle = query.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return true
    val coin = coinWithImages.coin
    return listOf(
        coin.id.toString(),
        coin.title,
    ).plus(coinWithImages.images.map { it.fileName }).any { value ->
        value.lowercase(Locale.ROOT).contains(needle)
    }
}

/** Builds pairwise review hints from visual groups and multiple photos within one entry. */
fun findVisualDuplicateCandidates(coins: List<CoinWithImages>): List<CoinDuplicateCandidate> {
    val imageOwners = coins.flatMap { coin ->
        coin.images.map { image -> image to coin }
    }
    val groups = imageOwners.groupBy { (image, _) -> imageGroupKey(image) }
    val candidates = linkedMapOf<String, CoinDuplicateCandidate>()

    groups.values.forEach { members ->
        if (members.size < 2) return@forEach
        val sorted = members.sortedBy { it.first.id }
        for (sourceIndex in sorted.indices) {
            for (targetIndex in sourceIndex + 1 until sorted.size) {
                val source = sorted[sourceIndex]
                val target = sorted[targetIndex]
                val candidate = CoinDuplicateCandidate(
                    sourceCoin = source.second,
                    sourceImage = source.first,
                    targetCoin = target.second,
                    targetImage = target.first,
                    score = 1f,
                    method = "VISUAL_GROUP",
                )
                val existing = candidates[candidate.pairKey]
                if (existing == null || candidate.score > existing.score) {
                    candidates[candidate.pairKey] = candidate
                }
            }
        }
    }
    coins.forEach { coin ->
        val sorted = coin.images.sortedBy { it.id }
        for (sourceIndex in sorted.indices) {
            for (targetIndex in sourceIndex + 1 until sorted.size) {
                val source = sorted[sourceIndex]
                val target = sorted[targetIndex]
                val candidate = CoinDuplicateCandidate(
                    sourceCoin = coin,
                    sourceImage = source,
                    targetCoin = coin,
                    targetImage = target,
                    score = 1f,
                    method = "COIN_PHOTOS",
                )
                if (candidate.pairKey !in candidates) {
                    candidates[candidate.pairKey] = candidate
                }
            }
        }
    }
    return candidates.values.sortedWith(
        compareByDescending<CoinDuplicateCandidate> { it.score }
            .thenBy { it.sourceCoin.coin.id }
            .thenBy { it.targetCoin.coin.id },
    )
}

fun findDuplicateCandidates(coins: List<CoinWithImages>): List<CoinDuplicateCandidate> =
    findVisualDuplicateCandidates(coins)

/** Builds display groups from photos within a coin, shared visual groups, and stored match edges. */
fun findVisualGroups(
    coins: List<CoinWithImages>,
    duplicateCandidates: List<CoinDuplicateCandidate> = emptyList(),
): List<CoinVisualGroup> {
    val owners = coins.flatMap { coin ->
        coin.images.map { image -> image to coin }
    }
    val imagesById = owners.associate { (image, _) -> image.id to image }
    val coinByImageId = owners.associate { (image, coin) -> image.id to coin }
    val parent = imagesById.keys.associateWith { it }.toMutableMap()

    fun find(imageId: Long): Long {
        var root = imageId
        while (parent.getValue(root) != root) root = parent.getValue(root)
        var current = imageId
        while (parent.getValue(current) != current) {
            val next = parent.getValue(current)
            parent[current] = root
            current = next
        }
        return root
    }

    fun union(firstId: Long, secondId: Long) {
        val firstRoot = find(firstId)
        val secondRoot = find(secondId)
        if (firstRoot != secondRoot) parent[secondRoot] = firstRoot
    }

    owners.groupBy { (image, _) -> imageGroupKey(image) }.values.forEach { members ->
        val firstId = members.first().first.id
        members.drop(1).forEach { (image, _) -> union(firstId, image.id) }
    }
    coins.forEach { coin ->
        val imageIds = coin.images.map { it.id }.distinct()
        imageIds.drop(1).forEach { union(imageIds.first(), it) }
    }
    duplicateCandidates.forEach { candidate ->
        if (candidate.sourceImage.id in imagesById && candidate.targetImage.id in imagesById) {
            union(candidate.sourceImage.id, candidate.targetImage.id)
        }
    }

    return imagesById.keys.groupBy { imageId -> find(imageId) }.values
        .filter { it.size > 1 }
        .map { imageIds ->
            val images = imageIds.mapNotNull(imagesById::get).sortedBy { it.id }
            val groupCoins = images.mapNotNull { coinByImageId[it.id] }
                .distinctBy { it.coin.id }
                .sortedBy { it.coin.id }
            val strongestCandidate = duplicateCandidates
                .filter { candidate ->
                    candidate.sourceImage.id in imageIds && candidate.targetImage.id in imageIds
                }
                .maxByOrNull { it.score }
            CoinVisualGroup(
                images = images,
                coins = groupCoins,
                score = strongestCandidate?.score ?: 1f,
                method = strongestCandidate?.method ?: "VISUAL_GROUP",
            )
        }
        .sortedBy { group -> group.images.minOf { it.id } }
}

data class CoinCollectionSummary(
    val totalCoinCount: Int,
    val uniqueTokenCount: Int,
)

data class CoinIdentityImage(
    val id: Long,
    val coinId: Long,
    val visualGroupId: Long? = null,
)

data class CoinIdentityLink(
    val sourceCoinId: Long,
    val targetCoinId: Long,
)

/** Counts connected coin identities using only IDs, visual groups, and stored match edges. */
fun summarizeCoinIdentityGraph(
    coinIds: List<Long>,
    images: List<CoinIdentityImage>,
    matchEdges: List<CoinIdentityLink> = emptyList(),
): CoinCollectionSummary {
    val knownCoinIds = coinIds.toSet()
    val knownImages = images.filter { it.coinId in knownCoinIds }
    val links = mutableListOf<CoinIdentityLink>()
    knownImages.groupBy { it.visualGroupId ?: it.id }.values.forEach { members ->
        val owners = members.map { it.coinId }.distinct()
        owners.drop(1).forEach { coinId ->
            links += CoinIdentityLink(owners.first(), coinId)
        }
    }
    matchEdges.forEach { edge ->
        if (edge.sourceCoinId in knownCoinIds && edge.targetCoinId in knownCoinIds) {
            links += edge
        }
    }

    val parent = knownCoinIds.associateWith { it }.toMutableMap()

    fun find(coinId: Long): Long {
        var root = coinId
        while (parent.getValue(root) != root) root = parent.getValue(root)
        var current = coinId
        while (parent.getValue(current) != current) {
            val next = parent.getValue(current)
            parent[current] = root
            current = next
        }
        return root
    }

    fun union(firstId: Long, secondId: Long) {
        val firstRoot = find(firstId)
        val secondRoot = find(secondId)
        if (firstRoot != secondRoot) parent[secondRoot] = firstRoot
    }

    links.forEach { union(it.sourceCoinId, it.targetCoinId) }
    return CoinCollectionSummary(
        totalCoinCount = coinIds.size,
        uniqueTokenCount = knownCoinIds.map { find(it) }.toSet().size,
    )
}

/** Applies the existing visual-group and stored-match rules to complete coin entries. */
fun summarizeCoinCollection(
    coins: List<CoinWithImages>,
    duplicateCandidates: List<CoinDuplicateCandidate> = emptyList(),
): CoinCollectionSummary {
    val images = coins.flatMap { coin ->
        coin.images.map { image ->
            CoinIdentityImage(
                id = image.id,
                coinId = coin.coin.id,
                visualGroupId = image.visualGroupId,
            )
        }
    }
    val coinByImageId = images.associate { it.id to it.coinId }
    val matchEdges = duplicateCandidates.mapNotNull { candidate ->
        val sourceCoinId = coinByImageId[candidate.sourceImage.id] ?: return@mapNotNull null
        val targetCoinId = coinByImageId[candidate.targetImage.id] ?: return@mapNotNull null
        CoinIdentityLink(sourceCoinId, targetCoinId)
    }
    return summarizeCoinIdentityGraph(
        coinIds = coins.map { it.coin.id },
        images = images,
        matchEdges = matchEdges,
    )
}

fun groupedCoins(
    coins: List<CoinWithImages>,
    duplicateCandidates: List<CoinDuplicateCandidate> = emptyList(),
): List<CoinWithImages> {
    val groupedIds = groupedCoinIds(coins, duplicateCandidates)
    return coins.filter { it.coin.id in groupedIds }
}

/** Returns only coins that do not belong to a visual group or stored match. */
fun uniqueCoinsByVisualGroup(
    coins: List<CoinWithImages>,
    duplicateCandidates: List<CoinDuplicateCandidate> = emptyList(),
): List<CoinWithImages> {
    val groupedIds = groupedCoinIds(coins, duplicateCandidates)
    return coins.filterNot { it.coin.id in groupedIds }
}

private fun groupedCoinIds(
    coins: List<CoinWithImages>,
    duplicateCandidates: List<CoinDuplicateCandidate>,
): Set<Long> = findVisualGroups(coins, duplicateCandidates)
    .flatMap { group -> group.coins.map { it.coin.id } }
    .toSet()

private fun imageGroupKey(image: CoinImage): Long = image.visualGroupId ?: image.id
