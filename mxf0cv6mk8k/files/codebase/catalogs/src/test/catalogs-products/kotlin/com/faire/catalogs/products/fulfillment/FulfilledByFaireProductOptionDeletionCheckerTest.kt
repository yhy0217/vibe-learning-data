package com.faire.catalogs.products.fulfillment

import com.faire.catalogs.products.fulfillment.service.FulfilledByFaireProductOptionDeletionChecker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireProductOptionDeletionCheckerTest {
    @Test
    fun `positive on-hand counts as stock`() {
        assertThat(FulfilledByFaireProductOptionDeletionChecker.hasStock(InventoryQuantity.Quantity.get(1))).isTrue()
    }

    @Test
    fun `zero on-hand does not count as stock`() {
        assertThat(FulfilledByFaireProductOptionDeletionChecker.hasStock(InventoryQuantity.Quantity.Zero)).isFalse()
    }

    @Test
    fun `untracked on-hand does not count as stock`() {
        assertThat(FulfilledByFaireProductOptionDeletionChecker.hasStock(InventoryQuantity.Untracked)).isFalse()
    }

    @Test
    fun `oversold on-hand does not count as stock`() {
        assertThat(FulfilledByFaireProductOptionDeletionChecker.hasStock(InventoryQuantity.Quantity.get(-1))).isFalse()
    }
}
