package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class AvailabilitySortEnumNamesTest {
    @Test
    fun `inventory status names sort in stock then low stock then out of stock`() {
        assertThat(ProductOptionInventoryStatus.entries.sortedBy { it.name }).containsExactly(
            ProductOptionInventoryStatus.IN_STOCK,
            ProductOptionInventoryStatus.LOW_STOCK,
            ProductOptionInventoryStatus.OUT_OF_STOCK,
        )
    }

    @Test
    fun `brand availability names sort unknown then in stock then out of stock`() {
        assertThat(Product.BrandAvailability.entries.sortedBy { it.name }).containsExactly(
            Product.BrandAvailability.BRAND_AVAILABILITY_UNKNOWN,
            Product.BrandAvailability.IN_STOCK,
            Product.BrandAvailability.OUT_OF_STOCK,
        )
    }
}
