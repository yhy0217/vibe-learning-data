package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupProductOptionDiffCalculator.SellingPlanGroupProductOptionDiffChunk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val LARGE_CAP = 100
private const val SMALL_CAP = 2

@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupProductOptionDiffCalculatorTest {
    @Test
    fun `option in target but not stored is added under its product`() {
        val chunks = calculateDiff(
            existing = mapOf(),
            target = mapOf(productId(1) to optionIds(11)),
            maxChangesPerChunk = LARGE_CAP,
        )

        assertThat(chunks).containsExactly(
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(1) to optionIds(11)),
                productOptionIdsToRemoveByProductId = mapOf(),
            ),
        )
    }

    @Test
    fun `option stored but not in target is removed under its product`() {
        val chunks = calculateDiff(
            existing = mapOf(productId(1) to optionIds(11)),
            target = mapOf(),
            maxChangesPerChunk = LARGE_CAP,
        )

        assertThat(chunks).containsExactly(
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(),
                productOptionIdsToRemoveByProductId = mapOf(productId(1) to optionIds(11)),
            ),
        )
    }

    @Test
    fun `option on both sides appears in neither map`() {
        val chunks = calculateDiff(
            existing = mapOf(productId(1) to optionIds(11, 12)),
            target = mapOf(productId(1) to optionIds(11, 13)),
            maxChangesPerChunk = LARGE_CAP,
        )

        assertThat(chunks).containsExactly(
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(1) to optionIds(13)),
                productOptionIdsToRemoveByProductId = mapOf(productId(1) to optionIds(12)),
            ),
        )
    }

    @Test
    fun `identical sets produce an empty list`() {
        val chunks = calculateDiff(
            existing = mapOf(productId(1) to optionIds(11), productId(2) to optionIds(21)),
            target = mapOf(productId(1) to optionIds(11), productId(2) to optionIds(21)),
            maxChangesPerChunk = LARGE_CAP,
        )

        assertThat(chunks).isEmpty()
    }

    @Test
    fun `product present on one side only has every option in that map`() {
        val chunks = calculateDiff(
            existing = mapOf(productId(2) to optionIds(21, 22)),
            target = mapOf(productId(1) to optionIds(11, 12)),
            maxChangesPerChunk = LARGE_CAP,
        )

        assertThat(chunks).containsExactly(
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(1) to optionIds(11, 12)),
                productOptionIdsToRemoveByProductId = mapOf(productId(2) to optionIds(21, 22)),
            ),
        )
    }

    @Test
    fun `a product's adds and removes land in the same chunk`() {
        val chunks = calculateDiff(
            existing = mapOf(productId(1) to optionIds(12)),
            target = mapOf(productId(1) to optionIds(11), productId(2) to optionIds(21)),
            maxChangesPerChunk = SMALL_CAP,
        )

        assertThat(chunks).containsExactly(
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(1) to optionIds(11)),
                productOptionIdsToRemoveByProductId = mapOf(productId(1) to optionIds(12)),
            ),
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(2) to optionIds(21)),
                productOptionIdsToRemoveByProductId = mapOf(),
            ),
        )
    }

    @Test
    fun `chunks count both additions and removals toward the change cap`() {
        val chunks = calculateDiff(
            existing = mapOf(productId(2) to optionIds(21)),
            target = mapOf(
                productId(1) to optionIds(11),
                productId(3) to optionIds(31),
            ),
            maxChangesPerChunk = SMALL_CAP,
        )

        assertThat(chunks).containsExactly(
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(1) to optionIds(11)),
                productOptionIdsToRemoveByProductId = mapOf(productId(2) to optionIds(21)),
            ),
            SellingPlanGroupProductOptionDiffChunk(
                productOptionIdsToAddByProductId = mapOf(productId(3) to optionIds(31)),
                productOptionIdsToRemoveByProductId = mapOf(),
            ),
        )
    }

    @Test
    fun `a product with more rows than the cap gets a chunk of its own`() {
        val chunks = calculateDiff(
            existing = mapOf(),
            target = mapOf(
                productId(1) to optionIds(11),
                productId(2) to optionIds(21, 22, 23),
                productId(3) to optionIds(31),
            ),
            maxChangesPerChunk = SMALL_CAP,
        )

        assertThat(chunks.map { productIds(it) }).containsExactly(
            setOf(productId(1)),
            setOf(productId(2)),
            setOf(productId(3)),
        )
    }

    @Test
    fun `every product appears in exactly one chunk`() {
        val target = (1L..7L).associate { productId(it) to optionIds(it * 10 + 1, it * 10 + 2) }

        val chunks = calculateDiff(existing = mapOf(), target = target, maxChangesPerChunk = 3)

        val productIdsAcrossChunks = chunks.flatMap { productIds(it) }
        assertThat(productIdsAcrossChunks).doesNotHaveDuplicates()
        assertThat(productIdsAcrossChunks).containsExactlyInAnyOrderElementsOf(target.keys)
    }

    @Test
    fun `non-positive cap is rejected`() {
        assertThatThrownBy {
            calculateDiff(existing = mapOf(), target = mapOf(), maxChangesPerChunk = 0)
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun calculateDiff(
        existing: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
        target: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
        maxChangesPerChunk: Int,
    ): List<SellingPlanGroupProductOptionDiffChunk> {
        return ShopifySellingPlanGroupProductOptionDiffCalculator.calculateDiffChunkedByProduct(
            existingOptionIdsByProductId = existing,
            targetOptionIdsByProductId = target,
            maxChangesPerChunk = maxChangesPerChunk,
        )
    }

    private fun productIds(chunk: SellingPlanGroupProductOptionDiffChunk): Set<Id<DbPosProduct>> =
        chunk.productOptionIdsToAddByProductId.keys + chunk.productOptionIdsToRemoveByProductId.keys

    private fun productId(id: Long): Id<DbPosProduct> = id.toId()

    private fun optionIds(vararg ids: Long): Set<Id<DbPosProductOption>> = ids.asList().mapToSet { it.toId() }
}
