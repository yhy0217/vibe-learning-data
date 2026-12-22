package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductOptionUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class VariantImportRequestBatcherTest {
    @Test
    fun `keeps a single request when the new options fit in one request`() {
        val creates = creates(3)
        val updates = listOf(update("po_1"), update("po_2"))

        val batches = VariantImportRequestBatcher.split(
            optionsToCreate = creates,
            optionsToUpdate = updates,
            unchangedOptionUpdateTokens = setOf("po_1"),
            maxNewOptionsPerRequest = 3,
            isBatchingEnabled = true,
        )

        assertThat(batches).containsExactly(
            VariantImportRequestBatch(
                kind = VariantImportRequestKind.SINGLE_REQUEST,
                optionsToCreate = creates,
                optionsToUpdate = updates,
            ),
        )
    }

    @Test
    fun `keeps a single request when batching is disabled`() {
        val creates = creates(5)
        val updates = listOf(update("po_1"))

        val batches = VariantImportRequestBatcher.split(
            optionsToCreate = creates,
            optionsToUpdate = updates,
            unchangedOptionUpdateTokens = setOf(),
            maxNewOptionsPerRequest = 2,
            isBatchingEnabled = false,
        )

        assertThat(batches).containsExactly(
            VariantImportRequestBatch(
                kind = VariantImportRequestKind.SINGLE_REQUEST,
                optionsToCreate = creates,
                optionsToUpdate = updates,
            ),
        )
    }

    @Test
    fun `sends changed updates before new options in bounded batches`() {
        val creates = creates(5)

        val batches = VariantImportRequestBatcher.split(
            optionsToCreate = creates,
            optionsToUpdate = listOf(update("po_1"), update("po_2"), update("po_faire_only")),
            unchangedOptionUpdateTokens = setOf("po_2"),
            maxNewOptionsPerRequest = 2,
            isBatchingEnabled = true,
        )

        assertThat(batches.map { it.kind }).containsExactly(
            VariantImportRequestKind.VARIATION_UPDATES,
            VariantImportRequestKind.NEW_OPTIONS,
            VariantImportRequestKind.NEW_OPTIONS,
            VariantImportRequestKind.NEW_OPTIONS,
        )
        assertThat(batches.first().optionsToCreate).isEmpty()
        assertThat(batches.first().optionsToUpdate.map { it.token }).containsExactly("po_1", "po_faire_only")
        assertThat(batches.drop(1).map { it.optionsToCreate.keys }).containsExactly(setOf(0, 1), setOf(2, 3), setOf(4))
        assertThat(batches.drop(1).flatMap { it.optionsToUpdate }).isEmpty()
    }

    @Test
    fun `clamps the configured batch size to the supported range`() {
        val tooSmall = VariantImportRequestBatcher.split(
            optionsToCreate = creates(2),
            optionsToUpdate = listOf(),
            unchangedOptionUpdateTokens = setOf(),
            maxNewOptionsPerRequest = 0,
            isBatchingEnabled = true,
        )
        val tooLarge = VariantImportRequestBatcher.split(
            optionsToCreate = creates(51),
            optionsToUpdate = listOf(),
            unchangedOptionUpdateTokens = setOf(),
            maxNewOptionsPerRequest = 1_000,
            isBatchingEnabled = true,
        )

        assertThat(tooSmall.drop(1).map { it.optionsToCreate.size }).containsExactly(1, 1)
        assertThat(tooLarge.drop(1).map { it.optionsToCreate.size }).containsExactly(50, 1)
    }

    private fun creates(count: Int): Map<Int, BrandProductOptionUpdate> {
        return (0 until count).associateWith { BrandProductOptionUpdate(idempotenceToken = "variant_import_$it") }
    }

    private fun update(token: String): BrandProductOptionUpdate = BrandProductOptionUpdate(token = token)
}
