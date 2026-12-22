package com.faire.shipping.shipments.actions

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.api.UnprocessableEntity
import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER_ISSUE_RETURN
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETURN_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.proto.data.Address
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostPaymentType.PaymentType.RECEIVER
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcResponse
import com.faire.shipping.proto.GetSwfRatesExpandedAddress
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val DEFAULT_PARCEL = Parcel(
    weight = Weight(weightValue = 160.0, weightUnit = MassUnit.OUNCES),
    dimension = Dimension(height = 6.0, width = 12.0, length = 12.0, unit = DistanceUnit.INCHES),
)

/**
 * Carrier-behaviour coverage for [BuyAndCreateReturnShipmentsRPCAction]. Replaces the EasyPost-bound
 * assertions that previously lived in `ReturnOrderShipmentsApiTest` in the monolith — these tests
 * now exercise the real handler with synthetic requests and assert on `FakeEasyPostServiceApi`
 * outputs. Monolith tests keep workflow / state coverage and use the lightweight
 * `FakeShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BuyAndCreateReturnShipmentsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var buyAndCreateReturnShipmentsRPCAction: BuyAndCreateReturnShipmentsRPCAction

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `is return flag is true by default`() {
        runAction(buildRequest(carrier = "USPS", carrierService = "USPS"))

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("USPS")
            assertThat(selected_rate!!.service).isEqualTo("USPS")
            assertThat(is_return).isTrue()
        }
    }

    @Test
    fun `is return flag is false for FedEx`() {
        runAction(buildRequest(carrier = "FedEx", carrierService = "FEDEX_GROUND"))

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("FedEx")
            assertThat(selected_rate!!.service).isEqualTo("FEDEX_GROUND")
            assertThat(is_return).isFalse()
        }
    }

    @Test
    fun `is return flag is false for UPS`() {
        runAction(buildRequest(carrier = "UPS", carrierService = "Ground"))

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("UPS")
            assertThat(selected_rate!!.service).isEqualTo("Ground")
            assertThat(is_return).isFalse()
        }
    }

    @Test
    fun `return shipment sets UPS consignee type to business`() {
        runAction(buildRequest(carrier = "UPS", carrierService = "Ground"))

        assertThat(easyPostServiceApi.boughtShipments[0].first.options?.carrier_options?.ups?.consignee_type)
            .isEqualTo("business")
    }

    @Test
    fun `return shipment has payment type as receiver on CAN to US return`() {
        runAction(
            buildRequest(
                sender = CANADA_ADDRESS,
                recipient = USA_ADDRESS,
                carrier = "FedEx",
                carrierService = "FEDEX_GROUND",
            ),
        )

        assertThat(easyPostServiceApi.boughtShipments).hasSize(1)
        assertThat(easyPostServiceApi.boughtShipments[0].first.options!!.payment!!.type).isEqualTo(RECEIVER)
        assertThat(easyPostServiceApi.boughtShipments[0].first.options!!.carrier_notification_email)
            .isEqualTo("carrier-support@faire.com")
    }

    @Test
    fun `return shipment does not have payment type as receiver on US to US return`() {
        runAction(
            buildRequest(
                sender = USA_ADDRESS,
                recipient = USA_ADDRESS,
                carrier = "FedEx",
                carrierService = "FEDEX_GROUND",
            ),
        )

        assertThat(easyPostServiceApi.boughtShipments).hasSize(1)
        assertThat(easyPostServiceApi.boughtShipments[0].first.options?.payment).isNull()
        assertThat(easyPostServiceApi.boughtShipments[0].first.options?.carrier_notification_email)
            .isEqualTo("carrier-support@faire.com")
    }

    @Test
    fun `UK returns can use FedEx DISTANCE_DEFERRED service when rate is available`() {
        easyPostServiceApi.availableRateBuilders = mapOf(
            "FEDEX" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_DISTANCE_DEFERRED",
                rate = FakeEasyPostServiceApi.FEDEX_RATE_CENTS_FORMATTED,
                currency = "USD",
                list_rate = FakeEasyPostServiceApi.FEDEX_LIST_RATE_CENTS_FORMATTED,
                id = "FEDEX",
            ),
        )

        runAction(
            buildRequest(
                sender = UK_ADDRESS,
                recipient = USA_ADDRESS,
                carrier = "FedEx",
                carrierService = "FEDEX_DISTANCE_DEFERRED",
            ),
        )

        with(easyPostServiceApi.lastBoughtShipment) {
            assertThat(selected_rate!!.carrier).isEqualTo("FedEx")
            assertThat(selected_rate!!.service).isEqualTo("FEDEX_DISTANCE_DEFERRED")
            assertThat(is_return).isFalse()
        }
    }

    @Test
    fun `return order token is the vendor order reference`() {
        val returnOrderToken = Token.generate<RETURN_ORDER>()

        runAction(buildRequest(returnOrderToken = returnOrderToken, carrier = "FedEx", carrierService = "FEDEX_GROUND"))

        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.reference).isEqualTo(returnOrderToken.id)
    }

    @Test
    fun `issue return token is the vendor order reference when there is no return order`() {
        val issueReturnToken = Token.generate<BRAND_ORDER_ISSUE_RETURN>()

        runAction(
            buildRequest(
                returnOrderToken = null,
                brandOrderIssueReturnToken = issueReturnToken,
                carrier = "FedEx",
                carrierService = "FEDEX_GROUND",
            ),
        )

        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.reference).isEqualTo(issueReturnToken.id)
        assertThat(easyPostServiceApi.boughtShipments).hasSize(1)
    }

    @Test
    fun `request without a return order or issue return token is rejected before calling the vendor`() {
        assertThatThrownBy {
            runAction(buildRequest(returnOrderToken = null, carrier = "FedEx", carrierService = "FEDEX_GROUND"))
        }.isBadRequest("Either returnOrderToken or brandOrderIssueReturnToken is required")
        assertThat(easyPostServiceApi.lastCreateOrderRequest).isNull()
    }

    @Test
    fun `missing carrier rate throws and logs`() {
        // Default rate map has FEDEX_GROUND but not FEDEX_DISTANCE_DEFERRED.
        assertThatThrownBy {
            runAction(buildRequest(carrier = "FedEx", carrierService = "FEDEX_DISTANCE_DEFERRED"))
        }
            .isInstanceOf(UnprocessableEntity::class.java)
            .hasMessageContaining("No shipments have FedEx/FEDEX_DISTANCE_DEFERRED rates available")
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("No FedEx/FEDEX_DISTANCE_DEFERRED rates available for shipment")
    }

    @Test
    fun `EasyPost createOrder failures propagate with the carrier message`() {
        easyPostServiceApi.failNextCreateOrderWithError(
            error = EasyPostError.Error(
                code = "PARAMETER.INVALID_TYPE",
                message = "Failed to create shipments",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        field_ = "order.shipments.0.parcel.length",
                        message = "must be greater than 0",
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            runAction(buildRequest(carrier = "FedEx", carrierService = "FEDEX_GROUND"))
        }
            .isInstanceOf(EasyPostShipmentServiceException::class.java)
            .satisfies { throwable ->
                val exception = throwable as EasyPostShipmentServiceException
                assertThat(exception.type).isEqualTo(EasyPostShipmentServiceException.Type.PARAMETERS_INVALID)
                assertThat(exception.debugMessage).contains("order.shipments.0.parcel.length")
                assertThat(exception.debugMessage).contains("must be greater than 0")
            }
        assertThat(TestErrorAppender.takeLastMessage()).contains("Failed to create EasyPost Order")
    }

    @Test
    fun `EasyPost buyOrder failures propagate with the carrier message`() {
        easyPostServiceApi.failNextBuyOrderWithError(
            error = EasyPostError.Error(
                code = "ORDER.ALREADY_PURCHASED",
                message = "Failed to buy shipments",
            ),
        )

        assertThatThrownBy {
            runAction(buildRequest(carrier = "FedEx", carrierService = "FEDEX_GROUND"))
        }
            .isInstanceOf(EasyPostShipmentServiceException::class.java)
            .extracting("type")
            .isEqualTo(EasyPostShipmentServiceException.Type.ORDER_ALREADY_PURCHASED)
        assertThat(TestErrorAppender.takeLastMessage()).contains("Failed to buy EasyPost Order")
    }

    private fun runAction(request: BuyAndCreateReturnShipmentsRpcRequest): BuyAndCreateReturnShipmentsRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            buyAndCreateReturnShipmentsRPCAction.BuyAndCreateReturnShipments(request)
        }

    private fun buildRequest(
        sender: Address = USA_ADDRESS,
        recipient: Address = USA_ADDRESS,
        returnOrderToken: Token<RETURN_ORDER>? = Token.generate(),
        brandOrderIssueReturnToken: Token<BRAND_ORDER_ISSUE_RETURN>? = null,
        carrier: String,
        carrierService: String,
    ): BuyAndCreateReturnShipmentsRpcRequest {
        return BuyAndCreateReturnShipmentsRpcRequest(
            returnOrderToken = returnOrderToken?.id,
            brandOrderIssueReturnToken = brandOrderIssueReturnToken?.id,
            retailerToken = Token.generate<RETAILER>().id,
            retailerCurrency = "USD",
            senderAddress = sender.toExpandedAddress(),
            recipientAddress = recipient.toExpandedAddress(),
            numberOfParcels = 1,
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
