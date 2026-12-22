package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ChunkMetadata
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CHRISTMAS_TREE_EMOJI = "🎄"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ChunkMetadataTest {
    @Test
    fun `keeps the batch operation item key unchanged when it fits`() {
        val productName = "a".repeat(126)

        val key = ChunkMetadata(chunkKey = productName, rowNumbers = listOf(4, 5)).getKeyForBatchOperationItem()

        assertThat(key).isEqualTo("$productName:4")
    }

    @Test
    fun `caps the product name and keeps the row number when the key would be too long`() {
        val productName = "b".repeat(255)

        val key = ChunkMetadata(chunkKey = productName, rowNumbers = listOf(250)).getKeyForBatchOperationItem()

        assertThat(key).isEqualTo("${"b".repeat(124)}:250")
    }

    @Test
    fun `does not split an emoji when capping the product name`() {
        val productName = "c".repeat(125) + CHRISTMAS_TREE_EMOJI + "d".repeat(10)

        val key = ChunkMetadata(chunkKey = productName, rowNumbers = listOf(4)).getKeyForBatchOperationItem()

        assertThat(key).isEqualTo("${"c".repeat(125)}:4")
    }
}
