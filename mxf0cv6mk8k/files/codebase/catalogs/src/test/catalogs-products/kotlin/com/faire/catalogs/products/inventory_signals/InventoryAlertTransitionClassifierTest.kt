package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductInventoryStatus.IN_STOCK
import com.faire.catalogs.inventory.api.ProductInventoryStatus.LOW_STOCK
import com.faire.catalogs.inventory.api.ProductInventoryStatus.OUT_OF_STOCK
import com.faire.catalogs.products.inventory_signals.service.InventoryAlertTransitionClassifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class InventoryAlertTransitionClassifierTest {

    private val allPairs = ProductInventoryStatus.entries.flatMap { from ->
        ProductInventoryStatus.entries.map { to -> from to to }
    }

    @Test
    fun `only worsening transitions into a target status are alertable`() {
        val targets = listOf(
            LOW_STOCK.name,
            OUT_OF_STOCK.name,
        )

        val alertable = allPairs.filter { (from, to) ->
            InventoryAlertTransitionClassifier.isAlertable(from, to, targets)
        }

        assertThat(alertable).containsExactlyInAnyOrder(
            IN_STOCK to LOW_STOCK,
            IN_STOCK to OUT_OF_STOCK,
            LOW_STOCK to OUT_OF_STOCK,
        )
    }

    @Test
    fun `default out of stock target ignores low stock transitions`() {
        val alertable = allPairs.filter { (from, to) ->
            InventoryAlertTransitionClassifier.isAlertable(
                from,
                to,
                listOf(OUT_OF_STOCK.name),
            )
        }

        assertThat(alertable).containsExactlyInAnyOrder(
            IN_STOCK to OUT_OF_STOCK,
            LOW_STOCK to OUT_OF_STOCK,
        )
    }

    @Test
    fun `empty target list is never alertable`() {
        val alertable = allPairs.filter { (from, to) ->
            InventoryAlertTransitionClassifier.isAlertable(from, to, listOf())
        }

        assertThat(alertable).isEmpty()
    }
}
