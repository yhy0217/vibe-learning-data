package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsResolver
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsUpdateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class InventorySignalsResolverTest {
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `inventoryStatus is LOW_STOCK when the row says LOW_STOCK`() {
        val result = resolve(inventoryStatus = ProductInventoryStatus.LOW_STOCK)

        assertThat(result.inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `inventoryStatus is IN_STOCK when the row says IN_STOCK`() {
        val result = resolve(inventoryStatus = ProductInventoryStatus.IN_STOCK)

        assertThat(result.inventoryStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `inventoryStatus is OUT_OF_STOCK when the row says OUT_OF_STOCK`() {
        val result = resolve(inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK)

        assertThat(result.inventoryStatus).isEqualTo(ProductInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `inventoryStatus is null when there is no row`() {
        val result = resolve(inventoryStatus = null)

        assertThat(result.inventoryStatus).isNull()
    }

    @Test
    fun `inventoryStatus is null when the row says UNKNOWN`() {
        val result = resolve(inventoryStatus = ProductInventoryStatus.UNKNOWN)

        assertThat(result.inventoryStatus).isNull()
    }

    @Test
    fun `isSellingFast is true when the row says true`() {
        val result = resolve(isSellingFast = true)

        assertThat(result.isSellingFast).isTrue()
    }

    @Test
    fun `isSellingFast is false when the row says false`() {
        val result = resolve(isSellingFast = false)

        assertThat(result.isSellingFast).isFalse()
    }

    @Test
    fun `isSellingFast is false when there is no row`() {
        val result = resolve(isSellingFast = null)

        assertThat(result.isSellingFast).isFalse()
    }

    @Test
    fun `token is the given product's id`() {
        val result = resolve()

        assertThat(result.token).isEqualTo(productToken.id)
    }

    private fun resolve(
        inventoryStatus: ProductInventoryStatus? = null,
        isSellingFast: Boolean? = null,
    ): InventorySignalsUpdateProduct = InventorySignalsResolver.resolve(
        productToken = productToken,
        inventoryStatus = inventoryStatus,
        isSellingFast = isSellingFast,
    )
}
