package com.faire.catalogs.pricing_parity.email

import com.faire.api.isBadRequest
import com.faire.brand.createBrand
import com.faire.brand.updateBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.email.endpoint.SendCatalogsBrazeEventAction
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachEventParameters
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.comms_planner.braze.eventsender.SendBrazeEventRequest
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.catalogs.braze.SendCatalogsBrazeEventRequest
import com.faire.proto.catalogs.braze.SendCatalogsBrazeEventResponse
import com.faire.scenario.TestScenarioRunner
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeIdentity
import com.faire.vendor.braze.client_data.MsrpMispricingIssueType
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAZE)
internal class SendCatalogsBrazeEventActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var admin: AdminUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        capabilitiesClient.reset()
        eventBus.clearAllEvents()
        brand = testScenarioRunner.setup(testScenarioFactory).brand
        admin = adminUserTesterFactory.create()
        capabilitiesClient.addUserCapability(
            admin.basicUser.token!!.toToken<USER>(),
            CapabilityEnum.SEND_BRAZE_EVENTS,
        )
    }

    @Test
    fun `sends MSRP_MISPRICING_RESOLUTION_OUTREACH and publishes SendBrazeEventRequest`() {
        val eventParametersJson = gson.toJson(
            MsrpMispricingResolutionOutreachEventParameters(
                brandToken = brand.token,
                pendingIssueCount = 3L,
                issueType = MsrpMispricingIssueType.OVERPRICED,
            ),
        )

        val response = admin.sendCatalogsBrazeEvent(
            brandToken = brand.token.id,
            eventName = BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH.name,
            eventParametersJson = eventParametersJson,
        )

        assertThat(response).isEqualTo(SendCatalogsBrazeEventResponse())

        val events = eventBus.listPublishedEvents<SendBrazeEventRequest>()
        assertThat(events).hasSize(1)
        val event = events.single()
        assertThat(event.eventName).isEqualTo(BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH)
        assertThat(event.toBrazeIdentity()).isEqualTo(BrazeIdentity.UserToken(brand.ownerUserToken!!))
        assertThat(event.propertiesJson).contains(brand.token.id)
        assertThat(event.propertiesJson).contains("3")
        assertThat(event.propertiesJson).contains(MsrpMispricingIssueType.OVERPRICED.name)
    }

    @Test
    fun `bad event name returns 400`() {
        assertThatThrownBy {
            admin.sendCatalogsBrazeEvent(
                brandToken = brand.token.id,
                eventName = "NON_EXISTENT_EVENT",
                eventParametersJson = "{}",
            )
        }.isBadRequest("NON_EXISTENT_EVENT couldn't be parsed to a BrazeEventName")
    }

    @Test
    fun `brand with no resolvable recipient returns 400`() {
        val brandWithoutOwner = serviceEventFixture.createBrand(name = "No Owner Brand")
        serviceEventFixture.updateBrand(brandWithoutOwner.token) { brandEvent ->
            brandEvent.copy(ownerUserToken = null)
        }

        assertThatThrownBy {
            admin.sendCatalogsBrazeEvent(
                brandToken = brandWithoutOwner.token.id,
                eventName = BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH.name,
                eventParametersJson = gson.toJson(
                    MsrpMispricingResolutionOutreachEventParameters(
                        brandToken = brandWithoutOwner.token,
                        pendingIssueCount = 1L,
                    ),
                ),
            )
        }.isBadRequest("No Braze recipient found for brand ${brandWithoutOwner.token}")
    }
}

private fun AdminUserTester.sendCatalogsBrazeEvent(
    brandToken: String,
    eventName: String,
    eventParametersJson: String,
): SendCatalogsBrazeEventResponse {
    return action<SendCatalogsBrazeEventAction>().sendBrazeEvent(
        SendCatalogsBrazeEventRequest(
            brandToken = brandToken,
            eventName = eventName,
            eventParametersJson = eventParametersJson,
        ),
    )
}
