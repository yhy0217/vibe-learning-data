package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDiscrepancyResolverTest {

    @Test
    fun `a shipment stowed as declared is not a discrepancy`() {
        val items = listOf(item(expected = 10, stowed = 10), item(expected = 4, stowed = 4))

        assertThat(FulfillmentInboundShipmentDiscrepancyResolver.hasDiscrepancies(items)).isFalse()
    }

    @Test
    fun `stowing less than was declared is a discrepancy`() {
        val items = listOf(item(expected = 10, stowed = 10), item(expected = 4, stowed = 1))

        assertThat(FulfillmentInboundShipmentDiscrepancyResolver.hasDiscrepancies(items)).isTrue()
    }

    @Test
    fun `stowing more than was declared is a discrepancy`() {
        val items = listOf(item(expected = 4, stowed = 7))

        assertThat(FulfillmentInboundShipmentDiscrepancyResolver.hasDiscrepancies(items)).isTrue()
    }

    @Test
    fun `short and over items in the same shipment do not cancel out`() {
        val items = listOf(item(expected = 10, stowed = 7), item(expected = 4, stowed = 7))

        assertThat(FulfillmentInboundShipmentDiscrepancyResolver.hasDiscrepancies(items)).isTrue()
    }

    @Test
    fun `a shipment with no items is not a discrepancy`() {
        assertThat(FulfillmentInboundShipmentDiscrepancyResolver.hasDiscrepancies(listOf())).isFalse()
    }

    @Test
    fun `counts each SKU whose stowed quantity differs from what was declared`() {
        val items = listOf(
            item(expected = 10, stowed = 10),
            item(expected = 10, stowed = 8),
            item(expected = 4, stowed = 6),
        )

        assertThat(FulfillmentInboundShipmentDiscrepancyResolver.countMismatchedSkus(items)).isEqualTo(2)
    }

    private fun item(
        expected: Int,
        stowed: Int,
    ): FulfillmentInboundShipmentItemQuantities = FulfillmentInboundShipmentItemQuantities(
        expectedQuantity = expected,
        stowedQuantity = stowed,
    )
}
