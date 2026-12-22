package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.api.isUnavailable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val EXTERNAL_ID = "10290"
private const val OTHER_EXTERNAL_ID = "10291"
private const val CARRIER_NAME = "Old Dominion"
private const val OLD_CARRIER_NAME = "UPS"
private const val TRACKING_CODE = "1Z999AA10123456784"
private const val OTHER_TRACKING_CODE = "1Z999AA10123456785"
private const val OLD_TRACKING_CODE = "1Z999AA10123456786"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentTrackingUpdaterTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            MockVendorClientModule,
            NoopStringTranslatorModule,
        )
        .build()

    private object MockVendorClientModule : KAbstractModule() {
        override fun configure() {
            bind<FulfillmentVendorClient>().toInstance(mockk())
        }
    }

    @Inject
    private lateinit var trackingUpdater: FulfillmentInboundShipmentTrackingUpdater

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var fulfillmentVendorClient: FulfillmentVendorClient

    private val brandToken = Token.generate<BRAND>()

    @Before
    fun setUp() {
        clearMocks(fulfillmentVendorClient)
    }

    @Test
    fun `resends every tracked container to ShipBob and saves the carrier on every container`() {
        val inboundShipmentToken = seedSubmittedShipment()
        val firstContainerToken = seedContainer(inboundShipmentToken, containerNumber = 1)
        seedContainer(inboundShipmentToken, containerNumber = 2, carrier = OLD_CARRIER_NAME, trackingCode = OLD_TRACKING_CODE)
        seedContainer(inboundShipmentToken, containerNumber = 3)
        val vendorRequest = FulfillmentUpdateInboundShipmentTrackingRequest(
            carrierName = CARRIER_NAME,
            containers = listOf(
                FulfillmentUpdateInboundShipmentContainerTracking(containerNumber = 1, trackingCode = TRACKING_CODE),
                FulfillmentUpdateInboundShipmentContainerTracking(containerNumber = 2, trackingCode = OLD_TRACKING_CODE),
            ),
        )
        every { fulfillmentVendorClient.updateInboundShipmentTracking(brandToken, EXTERNAL_ID, vendorRequest) } returns Unit

        update(inboundShipmentToken, firstContainerToken to TRACKING_CODE)

        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(sortedBy { it.containerNumber }.map { Triple(it.containerNumber, it.carrier, it.trackingCode) })
                .containsExactly(
                    Triple(1, CARRIER_NAME, TRACKING_CODE),
                    Triple(2, CARRIER_NAME, OLD_TRACKING_CODE),
                    Triple(3, CARRIER_NAME, null),
                )
        }
    }

    @Test
    fun `rejects a tracking number already on another container without calling ShipBob`() {
        val inboundShipmentToken = seedSubmittedShipment()
        val firstContainerToken = seedContainer(inboundShipmentToken, containerNumber = 1)
        seedContainer(inboundShipmentToken, containerNumber = 2, trackingCode = TRACKING_CODE)

        assertThatThrownBy { update(inboundShipmentToken, firstContainerToken to TRACKING_CODE) }
            .isConflict("Tracking number $TRACKING_CODE is on more than one container")
    }

    @Test
    fun `allows moving a tracking number between containers in one update`() {
        val inboundShipmentToken = seedSubmittedShipment()
        val firstContainerToken = seedContainer(inboundShipmentToken, containerNumber = 1)
        val secondContainerToken = seedContainer(inboundShipmentToken, containerNumber = 2, trackingCode = TRACKING_CODE)
        every { fulfillmentVendorClient.updateInboundShipmentTracking(brandToken, EXTERNAL_ID, any()) } returns Unit

        update(inboundShipmentToken, firstContainerToken to TRACKING_CODE, secondContainerToken to OTHER_TRACKING_CODE)

        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(sortedBy { it.containerNumber }.map { it.trackingCode })
                .containsExactly(TRACKING_CODE, OTHER_TRACKING_CODE)
        }
    }

    @Test
    fun `rejects a container that is not part of the shipment`() {
        val inboundShipmentToken = seedSubmittedShipment()
        seedContainer(inboundShipmentToken, containerNumber = 1)
        val otherContainerToken = seedContainer(seedSubmittedShipment(externalId = OTHER_EXTERNAL_ID), containerNumber = 1)

        assertThatThrownBy { update(inboundShipmentToken, otherContainerToken to TRACKING_CODE) }
            .isBadRequest("Container ${otherContainerToken.id} is not part of this inbound shipment")
    }

    @Test
    fun `throws not found for another brand's shipment and leaves its tracking unchanged`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            createdVia = CreatedVia.BRAND_PORTAL,
            externalId = EXTERNAL_ID,
        )
        val containerToken = seedContainer(inboundShipmentToken, containerNumber = 1, trackingCode = OLD_TRACKING_CODE)

        assertThatThrownBy { update(inboundShipmentToken, containerToken to TRACKING_CODE) }
            .isNotFound("Inbound shipment not found")
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(single().trackingCode).isEqualTo(OLD_TRACKING_CODE)
        }
    }

    @Test
    fun `throws conflict while the shipment is still being submitted`() {
        val inboundShipmentToken = seedSubmittedShipment(status = Status.SUBMITTED)
        val containerToken = seedContainer(inboundShipmentToken, containerNumber = 1)

        assertThatThrownBy { update(inboundShipmentToken, containerToken to TRACKING_CODE) }
            .isConflict("Inbound shipment is still being submitted to the vendor and its tracking can't be updated yet")
    }

    @Test
    fun `updates tracking after the warehouse has finished receiving`() {
        val inboundShipmentToken = seedSubmittedShipment(status = Status.COMPLETED_WITH_DISCREPANCIES)
        val containerToken = seedContainer(inboundShipmentToken, containerNumber = 1)
        every { fulfillmentVendorClient.updateInboundShipmentTracking(brandToken, EXTERNAL_ID, any()) } returns Unit

        update(inboundShipmentToken, containerToken to TRACKING_CODE)

        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(single().trackingCode).isEqualTo(TRACKING_CODE)
        }
    }

    @Test
    fun `throws conflict once the shipment is cancelled`() {
        val inboundShipmentToken = seedSubmittedShipment(status = Status.CANCELLED)
        val containerToken = seedContainer(inboundShipmentToken, containerNumber = 1)

        assertThatThrownBy { update(inboundShipmentToken, containerToken to TRACKING_CODE) }
            .isConflict("Inbound shipment is CANCELLED and its tracking can't be updated")
    }

    @Test
    fun `throws conflict, logs and keeps the stored tracking when ShipBob rejects the update for an unknown reason`() {
        val inboundShipmentToken = seedSubmittedShipment()
        val containerToken = seedContainer(inboundShipmentToken, containerNumber = 1, trackingCode = OLD_TRACKING_CODE)
        every {
            fulfillmentVendorClient.updateInboundShipmentTracking(brandToken, EXTERNAL_ID, any())
        } throws FulfillmentVendorClientException.InboundShipmentTrackingRejected(
            trackingIssue = null,
            message = "Invalid box number(s): 3",
        )

        assertThatThrownBy { update(inboundShipmentToken, containerToken to TRACKING_CODE) }
            .isConflict("Vendor rejected the tracking update with UPDATE_FAILED")
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(single().trackingCode).isEqualTo(OLD_TRACKING_CODE)
        }
        assertThat(
            TestErrorAppender.removeMessagesContaining(
                "ShipBob rejected an inbound shipment tracking update for an unrecognized reason",
            ),
        ).isTrue()
    }

    @Test
    fun `throws service unavailable when ShipBob is temporarily unavailable`() {
        val inboundShipmentToken = seedSubmittedShipment()
        val containerToken = seedContainer(inboundShipmentToken, containerNumber = 1)
        every {
            fulfillmentVendorClient.updateInboundShipmentTracking(brandToken, EXTERNAL_ID, any())
        } throws FulfillmentVendorClientException.TemporarilyUnavailable(message = "ShipBob 502")

        assertThatThrownBy { update(inboundShipmentToken, containerToken to TRACKING_CODE) }
            .isUnavailable("The fulfillment partner is having trouble right now, try again in a few minutes")
    }

    private fun seedSubmittedShipment(
        status: Status = Status.AWAITING,
        externalId: String = EXTERNAL_ID,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> = fulfillmentInboundShipmentDbSeeder.seed(
        brandToken = brandToken,
        status = status,
        createdVia = CreatedVia.BRAND_PORTAL,
        externalId = externalId,
    )

    private fun seedContainer(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        containerNumber: Int,
        carrier: String? = null,
        trackingCode: String? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> = fulfillmentInboundShipmentContainerDbSeeder.seed(
        inboundShipmentToken = inboundShipmentToken,
        containerNumber = containerNumber,
        carrier = carrier,
        trackingCode = trackingCode,
    )

    private fun update(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vararg trackingCodesByContainerToken: Pair<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>, String>,
    ) {
        trackingUpdater.update(
            brandToken = brandToken,
            inboundShipmentToken = inboundShipmentToken,
            trackingUpdate = FulfillmentInboundShipmentTrackingUpdate(
                carrierName = CARRIER_NAME,
                containers = trackingCodesByContainerToken.map { (containerToken, trackingCode) ->
                    FulfillmentInboundShipmentTrackingUpdate.Container(
                        inboundShipmentContainerToken = containerToken,
                        trackingCode = trackingCode,
                    )
                },
            ),
        )
    }
}
