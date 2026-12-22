package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.isLowStockSignalSuppressed
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class LowStockSignalSuppressionTest {
    @Test
    fun `isLowStockSignalSuppressed is false for a chip-eligible product`() {
        assertThat(
            isLowStockSignalSuppressed(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
                allowSalesWhenOutOfStock = false,
                isPreorderable = false,
            ),
        ).isFalse()
    }

    @Test
    fun `isLowStockSignalSuppressed is true when any chip-eligibility condition fails`() {
        assertThat(
            isLowStockSignalSuppressed(
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
                saleState = Product.State.FOR_SALE,
                allowSalesWhenOutOfStock = false,
                isPreorderable = false,
            ),
        ).isTrue()
        assertThat(
            isLowStockSignalSuppressed(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.SALES_PAUSED,
                allowSalesWhenOutOfStock = false,
                isPreorderable = false,
            ),
        ).isTrue()
        assertThat(
            isLowStockSignalSuppressed(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
                allowSalesWhenOutOfStock = true,
                isPreorderable = false,
            ),
        ).isTrue()
        assertThat(
            isLowStockSignalSuppressed(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                saleState = Product.State.FOR_SALE,
                allowSalesWhenOutOfStock = false,
                isPreorderable = true,
            ),
        ).isTrue()
    }
}
