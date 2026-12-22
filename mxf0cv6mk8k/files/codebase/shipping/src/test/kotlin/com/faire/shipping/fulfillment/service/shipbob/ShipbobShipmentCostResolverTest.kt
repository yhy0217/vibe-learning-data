package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentSurcharge
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostResolver.Resolution
import com.faire.vendor.shipbob.models.ShipbobTransaction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SHIPMENT_ID = 10L

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobShipmentCostResolverTest {

    @Test
    fun `no transactions is unbilled`() {
        assertThat(ShipbobShipmentCostResolver.resolve(SHIPMENT_ID, listOf())).isEqualTo(Resolution.Unbilled)
    }

    @Test
    fun `a fully refunded shipping charge is unbilled`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(transaction(amount = 5.0), transaction(amount = -5.0, transactionType = "Refund")),
        )

        assertThat(resolution).isEqualTo(Resolution.Unbilled)
    }

    @Test
    fun `surcharges without a shipping charge are unbilled`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(transaction(amount = 0.8, transactionFee = "Outsourced Fuel Surcharge")),
        )

        assertThat(resolution).isEqualTo(Resolution.Unbilled)
    }

    @Test
    fun `a re-bill resolves to the charge that was not refunded`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 5.1),
                transaction(amount = -5.1, transactionType = "Refund"),
                transaction(amount = 7.25),
            ),
        )

        assertThat(resolution).isEqualTo(Resolution.Billed(cost(amount = 7.25)))
    }

    @Test
    fun `a re-bill at the same amount resolves to the new charge`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 5.0, transactionId = "txn_original"),
                transaction(amount = -5.0, transactionType = "Refund", transactionId = "txn_refund"),
                transaction(amount = 5.0, transactionId = "txn_rebill"),
            ),
        )

        assertThat(resolution).isEqualTo(Resolution.Billed(cost(amount = 5.0)))
    }

    @Test
    fun `a refund sent as a positive amount still cancels its charge`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 5.0),
                transaction(amount = 5.0, transactionType = "Refund"),
                transaction(amount = 7.25),
            ),
        )

        assertThat(resolution).isEqualTo(Resolution.Billed(cost(amount = 7.25)))
    }

    @Test
    fun `a refund that matches no charge is ignored`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(transaction(amount = 5.0), transaction(amount = -4.0, transactionType = "Refund")),
        )

        assertThat(resolution).isEqualTo(Resolution.Billed(cost(amount = 5.0)))
    }

    @Test
    fun `a residential refund leaves the base charge and prevents an estimate`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 5.0),
                transaction(amount = -5.0, transactionType = "Refund", transactionFee = "Residential Surcharge"),
                transaction(amount = -5.0, transactionType = "Refund", currencyCode = "CAD"),
            ),
        )

        assertThat(resolution).isEqualTo(Resolution.Billed(cost(amount = 5.0, residentialSurchargeMissing = false)))
    }

    @Test
    fun `more than one unrefunded shipping charge is unusable`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 5.0),
                transaction(amount = 6.0),
                transaction(amount = -4.0, transactionType = "Refund"),
            ),
        )

        assertThat(resolution).isEqualTo(
            Resolution.Unusable("Multiple shipping transactions found for shipment $SHIPMENT_ID, count: 2"),
        )
    }

    @Test
    fun `a shipping charge without a currency is unusable`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(transaction(amount = 5.0, currencyCode = null)),
        )

        assertThat(resolution).isEqualTo(
            Resolution.Unusable("Transaction currency code is null for shipment $SHIPMENT_ID"),
        )
    }

    @Test
    fun `refunded surcharges are dropped and the rest keep their order`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 20.0),
                transaction(amount = 3.05, transactionFee = "Residential Surcharge"),
                transaction(amount = -3.05, transactionFee = "Residential Surcharge", transactionType = "Refund"),
                transaction(amount = 0.8, transactionFee = "Outsourced Fuel Surcharge"),
                transaction(amount = 0.9, transactionFee = "Outsourced Fuel Surcharge"),
                transaction(amount = -0.8, transactionFee = "Outsourced Fuel Surcharge", transactionType = "Refund"),
                transaction(amount = 1.15, transactionFee = "Delivery Area Surcharge"),
                transaction(amount = 0.5, transactionFee = "Fragile Item"),
            ),
        )

        assertThat(resolution).isEqualTo(
            Resolution.Billed(
                cost(
                    amount = 20.0,
                    residentialSurchargeMissing = false,
                    surcharges = listOf(
                        ShipbobShipmentSurcharge(amount = 0.9, currencyCode = "USD"),
                        ShipbobShipmentSurcharge(amount = 1.15, currencyCode = "USD"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `dimensions, signature and peak surcharges are returned alongside the shipping charge`() {
        val resolution = ShipbobShipmentCostResolver.resolve(
            SHIPMENT_ID,
            listOf(
                transaction(amount = 15.0),
                transaction(amount = 12.0, transactionFee = "Dimensions Non-Standard Non-Compliance Fee"),
                transaction(amount = 7.5, transactionFee = "Signature Required Surcharge"),
                transaction(amount = 2.86, transactionFee = "Peak Season Surcharge"),
            ),
        )

        assertThat(resolution).isEqualTo(
            Resolution.Billed(
                cost(
                    amount = 15.0,
                    surcharges = listOf(
                        ShipbobShipmentSurcharge(amount = 12.0, currencyCode = "USD"),
                        ShipbobShipmentSurcharge(amount = 7.5, currencyCode = "USD"),
                        ShipbobShipmentSurcharge(amount = 2.86, currencyCode = "USD"),
                    ),
                ),
            ),
        )
    }

    private fun cost(
        amount: Double,
        surcharges: List<ShipbobShipmentSurcharge> = listOf(),
        residentialSurchargeMissing: Boolean = true,
    ): ShipbobShipmentCost = ShipbobShipmentCost(
        amount = amount,
        currencyCode = "USD",
        surcharges = surcharges,
        residentialSurchargeMissing = residentialSurchargeMissing,
    )

    private fun transaction(
        amount: Double,
        transactionFee: String = "Shipping",
        transactionType: String = "Charge",
        currencyCode: String? = "USD",
        transactionId: String = "txn_${transactionFee}_${transactionType}_$amount",
    ): ShipbobTransaction {
        return ShipbobTransaction(
            transactionId = transactionId,
            amount = amount,
            currencyCode = currencyCode,
            referenceId = SHIPMENT_ID.toString(),
            referenceType = "Shipment",
            transactionFee = transactionFee,
            transactionType = transactionType,
            chargeDate = null,
            invoiceDate = null,
            invoiceId = null,
            invoiceType = null,
            invoicedStatus = null,
            fulfillmentCenter = null,
            additionalDetails = null,
            taxes = null,
        )
    }
}
