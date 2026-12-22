package com.faire.catalogs.inventory.api

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductOptionInventoryQuantities
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class LocationInventoryQuantitiesTest {
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val otherProductOptionToken = Token.generate<PRODUCT_OPTION>()
    private val brandLocationToken = Token.generate<INVENTORY_LOCATION>()
    private val faireLocationToken = Token.generate<INVENTORY_LOCATION>()

    @Test
    fun `quantitiesByInventoryLocationToken returns the option's quantities at each location that has them`() {
        val quantitiesByLocation = listOf(
            LocationInventoryQuantities(
                inventoryLocationToken = brandLocationToken,
                managedBy = InventoryLocationManagedBy.BRAND,
                quantitiesByOption = mapOf(
                    productOptionToken to OptionInventoryQuantities(
                        onHand = InventoryQuantity.Quantity(7),
                        committed = InventoryQuantity.Quantity(3),
                    ),
                ),
            ),
            LocationInventoryQuantities(
                inventoryLocationToken = faireLocationToken,
                managedBy = InventoryLocationManagedBy.FAIRE,
                quantitiesByOption = mapOf(
                    otherProductOptionToken to OptionInventoryQuantities(
                        onHand = InventoryQuantity.Quantity(5),
                        committed = InventoryQuantity.Quantity(1),
                    ),
                ),
            ),
            LocationInventoryQuantities(
                inventoryLocationToken = null,
                managedBy = null,
                quantitiesByOption = mapOf(
                    productOptionToken to OptionInventoryQuantities(
                        onHand = InventoryQuantity.Quantity(9),
                        committed = InventoryQuantity.Quantity(2),
                    ),
                ),
            ),
        )

        assertThat(quantitiesByLocation.quantitiesByInventoryLocationToken(productOptionToken)).isEqualTo(
            mapOf(
                brandLocationToken to ProductOptionInventoryQuantities(
                    onHandQuantity = InventoryQuantity.Quantity(7).toProto(),
                    committedQuantity = InventoryQuantity.Quantity(3).toProto(),
                    availableQuantity = InventoryQuantity.Quantity(4).toProto(),
                ),
            ),
        )
    }
}
