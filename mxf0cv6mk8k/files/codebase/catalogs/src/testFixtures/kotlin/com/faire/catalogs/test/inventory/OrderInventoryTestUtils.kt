package com.faire.catalogs.test.inventory

import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat

/**
 * Test utility file for asserting on hand, committed and available inventory quantities.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
class OrderInventoryTestUtils @Inject internal constructor(
    private val transactor: Transactor,
    private val inventoryServiceRouter: InventoryServiceRouter,
    private val productOptionReferenceFetcher: InventoryProductOptionReferenceFetcher,
) {
    fun assertInventoryQuantities(
        productOptionToken: Token<PRODUCT_OPTION>,
        expectedOnHandUnits: Long? = null,
        expectedCommittedUnits: Long = 0,
        expectedAvailableUnits: Long? = null,
    ) {
        val expectedOnHandInventoryQuantity = expectedOnHandUnits.toInventoryQuantity()
        val expectedCommittedQuantity = expectedCommittedUnits.toInventoryQuantity()
        val expectedAvailableInventoryQuantity = expectedAvailableUnits.toInventoryQuantity()

        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryServiceRouter.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        assertThat(quantities.onHand).isEqualTo(expectedOnHandInventoryQuantity)
        assertThat(quantities.committed).isEqualTo(expectedCommittedQuantity)
        assertThat(quantities.available).isEqualTo(expectedAvailableInventoryQuantity)
    }

    fun assertProductOptionInventoryQuantities(inventoryMap: Map<Token<PRODUCT_OPTION>, InventoryQuantities>) {
        for ((productOptionToken, inventoryQuantities) in inventoryMap) {
            assertInventoryQuantities(
                productOptionToken = productOptionToken,
                expectedOnHandUnits = inventoryQuantities.onHandUnits,
                expectedCommittedUnits = inventoryQuantities.committedUnits,
                expectedAvailableUnits = inventoryQuantities.availableUnits,
            )
        }
    }

    fun resetCommittedUnits(productOptionToken: Token<PRODUCT_OPTION>, committedUnits: Long) {
        transactor.callPrimary { session ->
            val productToken = productOptionReferenceFetcher.findByToken(session, productOptionToken).productToken
            inventoryServiceRouter.resetCommittedUnits(
                session = session,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(
                    productOptionToken to InventoryQuantity.Quantity(committedUnits),
                ),
            )
        }
    }

    fun resetOnHandUnits(productOptionToken: Token<PRODUCT_OPTION>, onHandUnits: InventoryQuantity) {
        transactor.callPrimary { session ->
            val productToken = productOptionReferenceFetcher.findByToken(session, productOptionToken).productToken
            inventoryServiceRouter.resetOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to onHandUnits),
            )
        }
    }

    /**
     * Used to assert the 3 types of inventory quantities for a single product option.
     */
    data class InventoryQuantities(
        val onHandUnits: Long?,
        val committedUnits: Long,
        val availableUnits: Long?,
    )
}

private fun Long?.toInventoryQuantity(): InventoryQuantity {
    if (this == null) {
        return InventoryQuantity.Untracked
    }
    return InventoryQuantity.Quantity(this)
}
