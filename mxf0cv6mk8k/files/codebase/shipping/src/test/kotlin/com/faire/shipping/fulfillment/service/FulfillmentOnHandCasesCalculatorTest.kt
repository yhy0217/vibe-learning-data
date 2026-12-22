package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentOnHandCasesCalculatorTest {
    @Test
    fun `adds normal in flight cases to the fulfillable quantity`() {
        assertThat(calculate(fulfillable = 10, exception = 0, normal = 3)).isEqualTo(13)
    }

    @Test
    fun `ignores Faire exception cases that ShipBob does not report as exceptions`() {
        assertThat(calculate(fulfillable = 10, exception = 0, faireException = 63)).isEqualTo(10)
    }

    @Test
    fun `does not subtract ShipBob exception cases already covered by Faire exception orders`() {
        assertThat(calculate(fulfillable = 24, exception = 10, faireException = 10, normal = 1)).isEqualTo(25)
    }

    @Test
    fun `subtracts ShipBob exception cases that no Faire exception order covers`() {
        assertThat(calculate(fulfillable = 16, exception = 10)).isEqualTo(6)
    }

    @Test
    fun `nets mixed Faire and ShipBob exception cases against the fulfillable quantity`() {
        assertThat(calculate(fulfillable = 2100, exception = 132, faireException = 20, normal = 5)).isEqualTo(1993)
    }

    @Test
    fun `floors at zero`() {
        assertThat(calculate(fulfillable = 1, exception = 4, normal = 2)).isEqualTo(0)
    }

    @Test
    fun `adds in flight cases to a negative fulfillable quantity before flooring at zero`() {
        assertThat(calculate(fulfillable = -2, exception = 1, normal = 5)).isEqualTo(2)
    }

    @Test
    fun `falls back to the ShipBob on hand without a fulfillable quantity`() {
        assertThat(calculate(fulfillable = null, exception = 3, normal = 4)).isEqualTo(50)
    }

    private fun calculate(
        fulfillable: Long?,
        exception: Long,
        faireException: Long = 0L,
        normal: Long = 0L,
    ): Long {
        val inventoryItem = InventoryItem(
            vendorInventoryId = "12345",
            sku = "sku",
            onHandQuantity = 50,
            committedQuantity = 0,
            fulfillableQuantity = fulfillable,
            exceptionQuantity = exception,
        )
        return FulfillmentOnHandCasesCalculator.onHandCases(
            inventoryItem,
            FulfillmentInFlightCases(normalCases = normal, exceptionCases = faireException),
        )
    }
}
