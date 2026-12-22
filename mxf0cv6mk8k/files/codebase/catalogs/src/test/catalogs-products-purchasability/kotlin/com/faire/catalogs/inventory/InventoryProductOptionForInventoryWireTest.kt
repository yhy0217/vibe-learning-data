package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.InventoryProductOptionForInventoryWire
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class InventoryProductOptionForInventoryWireTest {
    @Test
    fun `effective option lifecycle is unpublished when product is unpublished but option row is still published`() {
        assertThat(
            InventoryProductOptionForInventoryWire.effectiveOptionLifecycleState(
                productLifecycleState = UNPUBLISHED,
                optionLifecycleState = PUBLISHED,
            ),
        ).isEqualTo(UNPUBLISHED)
    }

    @Test
    fun `effective option lifecycle matches option when product is published`() {
        assertThat(
            InventoryProductOptionForInventoryWire.effectiveOptionLifecycleState(
                productLifecycleState = PUBLISHED,
                optionLifecycleState = PUBLISHED,
            ),
        ).isEqualTo(PUBLISHED)
    }

    @Test
    fun `effective option lifecycle is draft when product is draft but option row is still published`() {
        assertThat(
            InventoryProductOptionForInventoryWire.effectiveOptionLifecycleState(
                productLifecycleState = DRAFT,
                optionLifecycleState = PUBLISHED,
            ),
        ).isEqualTo(DRAFT)
    }
}
