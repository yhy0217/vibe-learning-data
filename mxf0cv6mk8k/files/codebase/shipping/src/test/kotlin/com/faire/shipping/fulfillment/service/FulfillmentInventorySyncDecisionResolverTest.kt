package com.faire.shipping.fulfillment.service

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInventorySyncDecisionResolverTest {
    private val brandToken = Token.generate<BRAND>()
    private val faireLocationToken = Token.generate<INVENTORY_LOCATION>()

    private val singleLocationContext = FulfillmentMultiLocationContext(
        brandToken = brandToken,
        faireInventoryLocationToken = null,
    )
    private val multiLocationContext = FulfillmentMultiLocationContext(
        brandToken = brandToken,
        faireInventoryLocationToken = faireLocationToken,
    )

    @Test
    fun `warehouse stock keeps the option fulfilled by faire`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 12,
            allowSalesWhenOutOfStock = false,
            currentStrategy = FULFILLED_BY_BRAND,
            multiLocationContext = singleLocationContext,
        )!!

        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(12))
        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `warehouse stock keeps the option fulfilled by faire even when the product allows sales when out of stock`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 12,
            allowSalesWhenOutOfStock = true,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = singleLocationContext,
        )!!

        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(12))
        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `a zero option fulfilled by faire is handed back to the brand at zero`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 0,
            allowSalesWhenOutOfStock = false,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = singleLocationContext,
        )!!

        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(0))
        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `a zero option that is fulfilled by the brand is left untouched`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 0,
            allowSalesWhenOutOfStock = false,
            currentStrategy = FULFILLED_BY_BRAND,
            multiLocationContext = singleLocationContext,
        )

        assertThat(decision).isNull()
    }

    @Test
    fun `a zero option that has no strategy yet is left untouched`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 0,
            allowSalesWhenOutOfStock = false,
            currentStrategy = null,
            multiLocationContext = singleLocationContext,
        )

        assertThat(decision).isNull()
    }

    @Test
    fun `allow sales when out of stock hands a zero option back to the brand untracked`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 0,
            allowSalesWhenOutOfStock = true,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = singleLocationContext,
        )!!

        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Untracked)
        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `allow sales when out of stock hands a negative option back to the brand untracked`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = -3,
            allowSalesWhenOutOfStock = true,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = singleLocationContext,
        )!!

        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Untracked)
        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `a negative option is handed back to the brand at zero`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = -3,
            allowSalesWhenOutOfStock = false,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = singleLocationContext,
        )!!

        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(0))
        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `multi location only writes the faire location for an option that is already multi location`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 12,
            allowSalesWhenOutOfStock = true,
            currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION,
            multiLocationContext = multiLocationContext,
        )!!

        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
        assertThat(decision.inventoryLocationToken).isEqualTo(faireLocationToken)
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(12))
    }

    @Test
    fun `multi location keeps a zero option that is already multi location at zero even when the product allows sales when out of stock`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 0,
            allowSalesWhenOutOfStock = true,
            currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION,
            multiLocationContext = multiLocationContext,
        )!!

        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
        assertThat(decision.inventoryLocationToken).isEqualTo(faireLocationToken)
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(0))
    }

    @Test
    fun `multi location keeps an option fulfilled by faire on the brand location until it is multi location`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 12,
            allowSalesWhenOutOfStock = false,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = multiLocationContext,
        )!!

        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE)
        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(12))
    }

    @Test
    fun `multi location never switches an option fulfilled by the brand to multi location`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 12,
            allowSalesWhenOutOfStock = false,
            currentStrategy = FULFILLED_BY_BRAND,
            multiLocationContext = multiLocationContext,
        )!!

        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE)
        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(12))
    }

    @Test
    fun `multi location hands a zero option fulfilled by faire back to the brand until it is multi location`() {
        val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
            onHandQuantity = 0,
            allowSalesWhenOutOfStock = true,
            currentStrategy = FULFILLED_BY_FAIRE,
            multiLocationContext = multiLocationContext,
        )!!

        assertThat(decision.fulfillmentStrategy).isEqualTo(FULFILLED_BY_BRAND)
        assertThat(decision.inventoryLocationToken).isNull()
        assertThat(decision.onHandQuantity).isEqualTo(InventoryQuantity.Untracked)
    }

    @Test
    fun `a multi location option fails without a faire inventory location`() {
        assertThatThrownBy {
            FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
                onHandQuantity = 12,
                allowSalesWhenOutOfStock = false,
                currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION,
                multiLocationContext = singleLocationContext,
            )
        }.isIllegalStateException("Multi location option for $brandToken requires a FAIRE inventory location")
    }
}
