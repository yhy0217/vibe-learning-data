package com.faire.shipments

import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.settings.Settings
import com.faire.shipments.producers.CarrierRatesGraph
import com.faire.shipments.producers.CarrierRatesOutputProducer
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private const val UPS_DAP_ERROR_MESSAGE = "Please correct your address to display UPS rates."

@TagProductArea(ProductArea.SHIPPING)
internal class CarrierRatesOutputProducerTest {
    private val settings: Settings = mockk()
    private val env = mockk<Env> {
        every { this@mockk.isSandbox } returns false
    }

    private val producer = CarrierRatesOutputProducer(settings, env)

    @Test
    fun `produces includes UPS DAP error message when UPS DAP is enabled`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false

        val output = producer.produces(
            input = input(
                enableUpsDap = true,
                dutiesTaxesAndFeesBilledToFaire = false,
            ),
            generalShippingRateResultData = emptyResultData(
                carrierMessages = listOf(CarrierMessage(carrierName = "UPS", message = "fallback")),
            ),
            upsDapShippingRateResultData = emptyResultData(upsDapErrorMessage = UPS_DAP_ERROR_MESSAGE),
            dtfsShippingRateResultData = listOf(),
        )

        with(output.shippingRateResultData) {
            assertThat(upsDapErrorMessage).isEqualTo(UPS_DAP_ERROR_MESSAGE)
            assertThat(carrierMessages).containsExactly(CarrierMessage(carrierName = "UPS", message = "fallback"))
        }
    }

    @Test
    fun `produces omits UPS DAP error message when duties and taxes are billed to Faire`() {
        val output = producer.produces(
            input = input(
                enableUpsDap = true,
                dutiesTaxesAndFeesBilledToFaire = true,
            ),
            generalShippingRateResultData = emptyResultData(),
            upsDapShippingRateResultData = emptyResultData(upsDapErrorMessage = UPS_DAP_ERROR_MESSAGE),
            dtfsShippingRateResultData = listOf(),
        )

        assertThat(output.shippingRateResultData.upsDapErrorMessage).isNull()
    }

    @Test
    fun `produces uses batched DTFS results when duties and taxes are billed to Faire`() {
        val fedExRate = shippingRate(carrierName = "FedEx")
        val dhlExpressRate = shippingRate(carrierName = "DHLExpress")
        val dhlExpressMessage = CarrierMessage(carrierName = "DHLExpress", message = "dhl message")

        val output = producer.produces(
            input = input(enableUpsDap = false, dutiesTaxesAndFeesBilledToFaire = true),
            generalShippingRateResultData = emptyResultData(),
            upsDapShippingRateResultData = emptyResultData(),
            dtfsShippingRateResultData = listOf(
                resultData(rates = listOf(fedExRate)),
                resultData(rates = listOf(dhlExpressRate), carrierMessages = listOf(dhlExpressMessage)),
            ),
        )

        with(output.shippingRateResultData) {
            assertThat(shippingRatesData.flatMap { it.second }).containsExactly(fedExRate, dhlExpressRate)
            assertThat(carrierMessages).containsExactly(dhlExpressMessage)
        }
    }

    @Test
    fun `produces filters regular UPS rates when UPS DAP rates exist and delayed filtering is enabled`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns true
        val upsRate = shippingRate(carrierName = ShipmentCarrier.UPS.easyPostName)
        val upsSurePostRate = shippingRate(carrierName = ShipmentCarrier.UPS_SUREPOST.easyPostName)
        val fedExRate = shippingRate(carrierName = ShipmentCarrier.FEDEX.easyPostName)
        val upsDapRate = shippingRate(carrierName = ShipmentCarrier.UPS_DAP.easyPostName)

        val output = producer.produces(
            input = input(
                enableUpsDap = true,
                dutiesTaxesAndFeesBilledToFaire = false,
            ),
            generalShippingRateResultData = resultData(
                rates = listOf(upsRate, upsSurePostRate, fedExRate),
                carrierMessages = listOf(
                    CarrierMessage(carrierName = ShipmentCarrier.UPS.easyPostName, message = "regular UPS message"),
                    CarrierMessage(carrierName = ShipmentCarrier.FEDEX.easyPostName, message = "fedex message"),
                ),
            ),
            upsDapShippingRateResultData = resultData(rates = listOf(upsDapRate)),
            dtfsShippingRateResultData = listOf(),
        )

        with(output.shippingRateResultData) {
            assertThat(shippingRatesData.flatMap { it.second }).containsExactly(fedExRate, upsDapRate)
            assertThat(carrierMessages)
                .containsExactly(CarrierMessage(carrierName = ShipmentCarrier.FEDEX.easyPostName, message = "fedex message"))
            assertThat(upsDapErrorMessage).isNull()
        }
    }

    @Test
    fun `produces keeps regular UPS rates when delayed filtering is disabled`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false
        val upsRate = shippingRate(carrierName = ShipmentCarrier.UPS.easyPostName)
        val upsDapRate = shippingRate(carrierName = ShipmentCarrier.UPS_DAP.easyPostName)

        val output = producer.produces(
            input = input(
                enableUpsDap = true,
                dutiesTaxesAndFeesBilledToFaire = false,
            ),
            generalShippingRateResultData = resultData(rates = listOf(upsRate)),
            upsDapShippingRateResultData = resultData(rates = listOf(upsDapRate)),
            dtfsShippingRateResultData = listOf(),
        )

        assertThat(output.shippingRateResultData.shippingRatesData.flatMap { it.second })
            .containsExactly(upsRate, upsDapRate)
    }

    private fun input(
        enableUpsDap: Boolean,
        dutiesTaxesAndFeesBilledToFaire: Boolean,
    ): CarrierRatesGraph.Input {
        return mockk {
            every { this@mockk.dutiesTaxesAndFeesBilledToFaire } returns dutiesTaxesAndFeesBilledToFaire
            every { this@mockk.enableUpsDap } returns enableUpsDap
        }
    }

    private fun emptyResultData(
        carrierMessages: List<CarrierMessage> = listOf(),
        upsDapErrorMessage: String? = null,
    ): ShippingRateResultData {
        return ShippingRateResultData(
            shippingRatesData = listOf(),
            carrierMessages = carrierMessages,
            upsDapErrorMessage = upsDapErrorMessage,
        )
    }

    private fun resultData(
        rates: List<ShippingRateData>,
        carrierMessages: List<CarrierMessage> = listOf(),
    ): ShippingRateResultData {
        return ShippingRateResultData(
            shippingRatesData = listOf(Parcel() to rates),
            carrierMessages = carrierMessages,
        )
    }

    private fun shippingRate(carrierName: String): ShippingRateData {
        return ShippingRateData(
            faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
            faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
            apiVendor = ShippingApiVendor.EASYPOST,
            serviceName = "Ground",
            carrierName = carrierName,
            carrierAccountId = "carrier-account-$carrierName",
        )
    }
}
