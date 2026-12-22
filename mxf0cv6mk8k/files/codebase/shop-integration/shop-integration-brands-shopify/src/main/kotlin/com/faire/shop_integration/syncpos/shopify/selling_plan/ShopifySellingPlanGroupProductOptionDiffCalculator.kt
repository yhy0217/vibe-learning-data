package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal object ShopifySellingPlanGroupProductOptionDiffCalculator {
    data class SellingPlanGroupProductOptionDiffChunk(
        val productOptionIdsToAddByProductId: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
        val productOptionIdsToRemoveByProductId: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
    ) {
        companion object {
            fun empty(): SellingPlanGroupProductOptionDiffChunk {
                return SellingPlanGroupProductOptionDiffChunk(
                    productOptionIdsToAddByProductId = mapOf(),
                    productOptionIdsToRemoveByProductId = mapOf(),
                )
            }
        }
    }

    fun calculateDiffChunkedByProduct(
        existingOptionIdsByProductId: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
        targetOptionIdsByProductId: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
        maxChangesPerChunk: Int,
    ): List<SellingPlanGroupProductOptionDiffChunk> {
        require(maxChangesPerChunk > 0) { "maxChangesPerChunk must be positive, was $maxChangesPerChunk" }

        val chunks = mutableListOf<SellingPlanGroupProductOptionDiffChunk>()
        var currentChunk = SellingPlanGroupProductOptionDiffChunk.empty()
        var currentChunkProductOptionChangeCount = 0
        val productIdsToDiff = (existingOptionIdsByProductId.keys + targetOptionIdsByProductId.keys).sorted()
        for (productId in productIdsToDiff) {
            val existingOptionIds = existingOptionIdsByProductId[productId].orEmpty()
            val targetOptionIds = targetOptionIdsByProductId[productId].orEmpty()
            val optionIdsToAdd = targetOptionIds - existingOptionIds
            val optionIdsToRemove = existingOptionIds - targetOptionIds
            val productOptionChangeCount = optionIdsToAdd.size + optionIdsToRemove.size
            if (productOptionChangeCount == 0) continue

            if (
                currentChunkProductOptionChangeCount > 0 &&
                currentChunkProductOptionChangeCount + productOptionChangeCount > maxChangesPerChunk
            ) {
                chunks += currentChunk
                currentChunk = SellingPlanGroupProductOptionDiffChunk.empty()
                currentChunkProductOptionChangeCount = 0
            }
            if (optionIdsToAdd.isNotEmpty()) {
                currentChunk = currentChunk.copy(
                    productOptionIdsToAddByProductId = currentChunk.productOptionIdsToAddByProductId +
                        (productId to optionIdsToAdd),
                )
            }
            if (optionIdsToRemove.isNotEmpty()) {
                currentChunk = currentChunk.copy(
                    productOptionIdsToRemoveByProductId = currentChunk.productOptionIdsToRemoveByProductId +
                        (productId to optionIdsToRemove),
                )
            }
            currentChunkProductOptionChangeCount += productOptionChangeCount
        }
        if (currentChunkProductOptionChangeCount > 0) {
            chunks += currentChunk
        }
        return chunks
    }
}
