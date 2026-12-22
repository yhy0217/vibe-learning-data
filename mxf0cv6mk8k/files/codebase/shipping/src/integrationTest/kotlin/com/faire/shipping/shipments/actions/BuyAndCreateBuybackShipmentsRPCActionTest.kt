package com.faire.shipping.shipments.actions

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MAKER_BUYBACK_RETURN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.proto.data.Address
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.shipping.proto.GetSwfRatesExpandedAddress
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_PARCEL = Parcel(
    weight = Weight(weightValue = 160.0, weightUnit = MassUnit.OUNCES),
    dimension = Dimension(height = 6.0, width = 12.0, length = 12.0, unit = DistanceUnit.INCHES),
)

/**
 * Carrier `is_return` coverage for [BuyAndCreateBuybackShipmentsRPCAction], replacing the `is_return`
 * assertion that previously lived in `MakerBuybackTest` in the monolith. These tests pin the buyback
 * buyer's own `CARRIERS_WITHOUT_IS_RETURN` set against drift; the shared buy/error-handling behaviour
 * is already covered by `BuyAndCreateReturnShipmentsRPCActionTest`. Monolith tests keep workflow /
 * state coverage via the lightweight `FakeShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BuyAndCreateBuybackShipmentsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var buyAndCreateBuybackShipmentsRPCAction: BuyAndCreateBuybackShipmentsRPCAction

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `is return flag is true for carriers that support return labels`() {
        // USPS is not in CARRIERS_WITHOUT_IS_RETURN, so the buyback buyer flags it as a return.
        actionScopedRequestInformationProvider.enteringActionScope {
            buyAndCreateBuybackShipmentsRPCAction.BuyAndCreateBuybackShipments(
                buildRequest(carrier = "USPS", carrierService = "USPS"),
            )
        }

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("USPS")
            assertThat(selected_rate!!.service).isEqualTo("USPS")
            assertThat(is_return).isTrue()
        }
    }

    @Test
    fun `is return flag is false for FedEx`() {
        actionScopedRequestInformationProvider.enteringActionScope {
            buyAndCreateBuybackShipmentsRPCAction.BuyAndCreateBuybackShipments(
                buildRequest(carrier = "FedEx", carrierService = "FEDEX_GROUND"),
            )
        }

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("FedEx")
            assertThat(selected_rate!!.service).isEqualTo("FEDEX_GROUND")
            assertThat(is_return).isFalse()
        }
    }

    @Test
    fun `is return flag is false for UPS`() {
        actionScopedRequestInformationProvider.enteringActionScope {
            buyAndCreateBuybackShipmentsRPCAction.BuyAndCreateBuybackShipments(
                buildRequest(carrier = "UPS", carrierService = "Ground"),
            )
        }

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("UPS")
            assertThat(selected_rate!!.service).isEqualTo("Ground")
            assertThat(is_return).isFalse()
        }
    }

    @Test
    fun `buyback shipment sets UPS consignee type to business`() {
        actionScopedRequestInformationProvider.enteringActionScope {
            buyAndCreateBuybackShipmentsRPCAction.BuyAndCreateBuybackShipments(
                buildRequest(carrier = "UPS", carrierService = "Ground"),
            )
        }

        assertThat(easyPostServiceApi.boughtShipments[0].first.options?.carrier_options?.ups?.consignee_type)
            .isEqualTo("business")
    }

    private fun buildRequest(
        sender: Address = USA_ADDRESS,
        recipient: Address = USA_ADDRESS,
        carrier: String,
        carrierService: String,
    ): BuyAndCreateBuybackShipmentsRpcRequest {
        return BuyAndCreateBuybackShipmentsRpcRequest(
            makerBuybackReturnToken = Token.generate<MAKER_BUYBACK_RETURN>().id,
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            brandToUsdRate = CurrencyConversionRate(fromCurrency = "USD", toCurrency = "USD", rate = 1.0),
            senderAddress = sender.toExpandedAddress(),
            recipientAddress = recipient.toExpandedAddress(),
            parcel = DEFAULT_PARCEL,
            carrier = carrier,
            carrierService = carrierService,
        )
    }

    private fun Address.toExpandedAddress(): GetSwfRatesExpandedAddress = GetSwfRatesExpandedAddress(
        address = this,
        email = "test@example.com",
        phoneNumber = "555-0100",
    )
}
