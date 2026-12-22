package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentSurcharge
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentCostCalculatorTest {
    private val brandOrder = ShipbobSourceOrder.BrandOrder(Token.generate<BRAND>())
    private val cost = ShipbobShipmentCost(
        amount = 20.0,
        currencyCode = "USD",
        surcharges = listOf(
            ShipbobShipmentSurcharge(amount = 0.8, currencyCode = "USD"),
            ShipbobShipmentSurcharge(amount = 3.05, currencyCode = "USD"),
        ),
        residentialSurchargeMissing = true,
    )
    private val costWithMismatchedSurcharge = cost.copy(
        surcharges = listOf(ShipbobShipmentSurcharge(amount = 0.8, currencyCode = "CAD")),
    )

    @Test
    fun `adds surcharges for a brand order`() {
        assertThat(billedAmount(cost, estimateResidentialSurcharge = false)).isEqualTo(moneyOf(2385L, "USD"))
    }

    @Test
    fun `adds surcharges for a batched order`() {
        assertThat(billedAmount(cost, sourceOrder = ShipbobSourceOrder.BatchedOrder, estimateResidentialSurcharge = false))
            .isEqualTo(moneyOf(2385L, "USD"))
    }

    @Test
    fun `throws when a surcharge currency differs from the shipping currency`() {
        assertThatThrownBy {
            billedAmount(costWithMismatchedSurcharge)
        }.isIllegalStateException("Surcharge currency CAD differs from shipping currency USD")
    }

    @ParameterizedTest
    @CsvSource(
        "fedex, GROUND_HOME_DELIVERY, 2691",
        "FedExSmartPost, SMART_POST, 2691",
        "FedEx, FEDEX_GROUND, 2385",
        "UPS, 2nd Day Air®, 2385",
        "FedEx, , 2385",
        "FedEx, ' ', 2385",
    )
    fun `estimates only for eligible carrier services`(carrier: String, service: String?, expectedCents: Long) {
        assertThat(billedAmount(cost, carrier = carrier, carrierService = service))
            .isEqualTo(moneyOf(expectedCents, "USD"))
    }

    @Test
    fun `does not estimate for a non-USD box`() {
        assertThat(billedAmount(cost.copy(currencyCode = "CAD", surcharges = listOf())))
            .isEqualTo(moneyOf(2000L, "CAD"))
    }

    @Test
    fun `does not estimate for legacy queued costs with unclassified surcharges`() {
        val legacyCost = Gson().fromJson(
            """{"amount":20.0,"currencyCode":"USD","surcharges":[{"amount":3.06,"currencyCode":"USD"}]}""",
            ShipbobShipmentCost::class.java,
        )

        assertThat(billedAmount(legacyCost)).isEqualTo(moneyOf(2306L, "USD"))
    }

    private fun billedAmount(
        cost: ShipbobShipmentCost,
        sourceOrder: ShipbobSourceOrder = brandOrder,
        estimateResidentialSurcharge: Boolean = true,
        carrier: String = "FedEx",
        carrierService: String? = "Home Delivery®",
    ): FaireMoney = ShipbobShipmentCostCalculator.billedAmount(
        cost = cost,
        sourceOrder = sourceOrder,
        estimateResidentialSurcharge = estimateResidentialSurcharge,
        carrier = carrier,
        carrierService = carrierService,
    )
}
