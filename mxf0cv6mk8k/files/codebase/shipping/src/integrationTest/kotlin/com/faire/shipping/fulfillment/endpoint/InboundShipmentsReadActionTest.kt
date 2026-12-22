package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.proto.shipping.GetInboundShipmentResponse
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.users.BrandUserTester
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobReceivingOrderTestHelpers
import com.faire.vendor.shipbob.fakeReceivingOrderBoxLabelsPdf
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Response
import misk.web.ResponseBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXTERNAL_ID = 10290L

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentsReadActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var inboundShipmentsReadAction: InboundShipmentsReadAction

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        brandUserTester = brandUserTesterFactory.create()
    }

    @Test
    fun `get returns the brand's draft with its containers`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = brandUserTester.getBrandToken())
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken)
        brandUserTester.setUpSession()

        with(get(inboundShipmentToken).inboundShipment!!) {
            assertThat(summary!!.token).isEqualTo(inboundShipmentToken.id)
            assertThat(containers.map { it.token }).containsExactly(containerToken.id)
        }
    }

    @Test
    fun `get does not find another brand's shipment`() {
        val otherBrandDraftToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = Token.generate())
        brandUserTester.setUpSession()

        assertThatThrownBy { get(otherBrandDraftToken) }.isNotFound("Inbound shipment not found")
    }

    @Test
    fun `receiving labels returns the ShipBob labels pdf as a download`() {
        val inboundShipmentToken = seedSubmittedShipment()
        brandUserTester.setUpSession()

        val response = getReceivingLabels(inboundShipmentToken)

        assertThat(response.headers["Content-Disposition"])
            .isEqualTo("attachment; filename=\"${EXTERNAL_ID}_ReceivingLabel.pdf\"")
        val body = Buffer()
        response.body.writeTo(body)
        assertThat(body.readUtf8()).isEqualTo(fakeReceivingOrderBoxLabelsPdf(receivingOrderId = EXTERNAL_ID))
    }

    private fun seedSubmittedShipment(): Token<FULFILLMENT_INBOUND_SHIPMENT> {
        val brandToken = brandUserTester.getBrandToken()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        shipbobServiceApi.addReceivingOrder(
            ShipbobReceivingOrderTestHelpers.createShipbobWarehouseReceivingOrder(id = EXTERNAL_ID),
        )
        return fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = EXTERNAL_ID.toString())
    }

    private fun getReceivingLabels(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>): Response<ResponseBody> =
        actionScopedRequestInformationProvider.enteringActionScope {
            inboundShipmentsReadAction.getInboundShipmentReceivingLabels(inboundShipmentToken)
        }

    private fun get(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>): GetInboundShipmentResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            inboundShipmentsReadAction.getInboundShipment(inboundShipmentToken)
        }
}
