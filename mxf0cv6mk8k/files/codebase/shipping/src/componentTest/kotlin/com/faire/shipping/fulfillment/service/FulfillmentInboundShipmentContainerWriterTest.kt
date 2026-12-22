package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.TRACKING_CODE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_STATUS
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val IGNORED_CONTAINER_NUMBER = 99
private const val UPDATED_TRACKING_CODE = "1Z999AA10999999999"
private val ARRIVED_AT = DateTime(2026, 1, 20, 9, 0)
private val COUNTING_STARTED_AT = DateTime(2026, 1, 21, 9, 0)
private val RECEIVED_AT = DateTime(2026, 1, 22, 9, 0)
private val STOWED_AT = DateTime(2026, 2, 1, 9, 0)
private val DELETED_AT = DateTime(2026, 1, 15, 9, 0)
private val SYNCED_AT = DateTime(2026, 2, 2, 9, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentContainerWriterTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerWriter: FulfillmentInboundShipmentContainerWriter

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `an empty vendor container list leaves stored containers and items live`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedContainerWithItem(inboundShipmentToken, externalContainerId = EXTERNAL_CONTAINER_ID)

        val tokensByExternalContainerId = createOrUpdate(inboundShipmentToken, listOf())

        assertThat(tokensByExternalContainerId).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            assertThat(liveContainerTokens(session, inboundShipmentToken)).containsExactly(containerToken)
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = inboundShipmentToken,
                ).map { it.inboundShipmentContainerToken },
            ).containsExactly(containerToken)
        }
    }

    @Test
    fun `create maps vendor fields including STATUS_UNKNOWN`() {
        val inboundShipmentToken = seedInboundShipment()

        val createdTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    arrivedAt = ARRIVED_AT,
                    countingStartedAt = COUNTING_STARTED_AT,
                    receivedAt = RECEIVED_AT,
                    stowedAt = STOWED_AT,
                ),
            ),
        )
        val unknownStatusTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    status = Status.STATUS_UNKNOWN,
                    vendorStatus = "Mystery",
                ),
            ),
        )

        val createdContainerToken = createdTokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID)
        val unknownStatusContainerToken = unknownStatusTokensByExternalContainerId.getValue(OTHER_EXTERNAL_CONTAINER_ID)
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, createdContainerToken)) {
                assertThat(this.inboundShipmentToken).isEqualTo(inboundShipmentToken)
                assertThat(containerType).isEqualTo(ContainerType.BOX)
                assertThat(containerNumber).isEqualTo(CONTAINER_NUMBER)
                assertThat(status).isEqualTo(Status.AWAITING)
                assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
                assertThat(trackingCode).isEqualTo(TRACKING_CODE)
                assertThat(externalContainerId).isEqualTo(EXTERNAL_CONTAINER_ID)
                assertThat(arrivedAt).isEqualTo(ARRIVED_AT)
                assertThat(countingStartedAt).isEqualTo(COUNTING_STARTED_AT)
                assertThat(receivedAt).isEqualTo(RECEIVED_AT)
                assertThat(stowedAt).isEqualTo(STOWED_AT)
            }
            with(getStoredInboundShipmentContainer(session, unknownStatusContainerToken)) {
                assertThat(status).isEqualTo(Status.STATUS_UNKNOWN)
                assertThat(vendorStatus).isEqualTo("Mystery")
                assertThat(stowedAt).isNull()
            }
        }
    }

    @Test
    fun `factory-created unique-key row is updated on equal then higher rank`() {
        val inboundShipmentToken = seedInboundShipment()
        val existingContainerToken = seedExistingInboundShipmentContainer(
            inboundShipmentToken = inboundShipmentToken,
            status = Status.AWAITING,
            trackingCode = null,
        )

        val equalStatusTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.AWAITING,
                    trackingCode = UPDATED_TRACKING_CODE,
                    vendorStatus = "Awaiting Arrival",
                ),
            ),
        )
        assertThat(equalStatusTokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID))
            .isEqualTo(existingContainerToken)
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, existingContainerToken)) {
                assertThat(status).isEqualTo(Status.AWAITING)
                assertThat(trackingCode).isEqualTo(UPDATED_TRACKING_CODE)
                assertThat(vendorStatus).isEqualTo("Awaiting Arrival")
            }
        }

        val higherRankTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.ARRIVED,
                    vendorStatus = "Arrived",
                    trackingCode = UPDATED_TRACKING_CODE,
                    arrivedAt = ARRIVED_AT,
                ),
            ),
        )
        assertThat(higherRankTokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID))
            .isEqualTo(existingContainerToken)
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, existingContainerToken)) {
                assertThat(status).isEqualTo(Status.ARRIVED)
                assertThat(vendorStatus).isEqualTo("Arrived")
                assertThat(arrivedAt).isEqualTo(ARRIVED_AT)
                assertThat(trackingCode).isEqualTo(UPDATED_TRACKING_CODE)
            }
        }
    }

    @Test
    fun `lower rank or terminal hold omits the container from the returned map`() {
        val inboundShipmentToken = seedInboundShipment()
        val stowedContainerToken = createOrUpdate(
            inboundShipmentToken,
            listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(status = Status.STOWED, vendorStatus = "Stowed")),
        ).getValue(EXTERNAL_CONTAINER_ID)
        val cancelledContainerToken = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    status = Status.CANCELLED,
                    vendorStatus = "Cancelled",
                    containerNumber = OTHER_CONTAINER_NUMBER,
                ),
            ),
        ).getValue(OTHER_EXTERNAL_CONTAINER_ID)

        val omittedByRankTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(status = Status.RECEIVING, vendorStatus = "Counting"),
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    status = Status.STOWED,
                    vendorStatus = "Stowed",
                    containerNumber = OTHER_CONTAINER_NUMBER,
                ),
            ),
        )

        assertThat(omittedByRankTokensByExternalContainerId).isEmpty()

        val omittedUnknownStatusTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(status = Status.STATUS_UNKNOWN, vendorStatus = "Mystery"),
            ),
        )
        assertThat(omittedUnknownStatusTokensByExternalContainerId).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, stowedContainerToken)) {
                assertThat(status).isEqualTo(Status.STOWED)
                assertThat(vendorStatus).isEqualTo("Stowed")
            }
            with(getStoredInboundShipmentContainer(session, cancelledContainerToken)) {
                assertThat(status).isEqualTo(Status.CANCELLED)
                assertThat(vendorStatus).isEqualTo("Cancelled")
            }
        }
    }

    @Test
    fun `equal STOWED snapshot stays in the token map and refreshes tracking`() {
        val inboundShipmentToken = seedInboundShipment()
        val stowedContainerToken = createOrUpdate(
            inboundShipmentToken,
            listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(status = Status.STOWED, vendorStatus = "Stowed")),
        ).getValue(EXTERNAL_CONTAINER_ID)

        val equalStowedTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.STOWED,
                    vendorStatus = "Stowed",
                    trackingCode = UPDATED_TRACKING_CODE,
                ),
            ),
        )

        assertThat(equalStowedTokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID))
            .isEqualTo(stowedContainerToken)
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, stowedContainerToken)) {
                assertThat(status).isEqualTo(Status.STOWED)
                assertThat(vendorStatus).isEqualTo("Stowed")
                assertThat(trackingCode).isEqualTo(UPDATED_TRACKING_CODE)
            }
        }
    }

    @Test
    fun `null vendor snapshot fields on a later GET keep stored values`() {
        val inboundShipmentToken = seedInboundShipment()
        val createdTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    arrivedAt = ARRIVED_AT,
                    countingStartedAt = COUNTING_STARTED_AT,
                    receivedAt = RECEIVED_AT,
                    stowedAt = STOWED_AT,
                ),
            ),
        )
        val existingContainerToken = createdTokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID)

        val laterVendorGetTokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.ARRIVED,
                    vendorStatus = "Arrived",
                    trackingCode = null,
                    arrivedAt = null,
                    countingStartedAt = null,
                    receivedAt = null,
                    containerType = ContainerType.PALLET,
                    containerNumber = IGNORED_CONTAINER_NUMBER,
                    stowedAt = null,
                ),
            ),
        )

        assertThat(laterVendorGetTokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID))
            .isEqualTo(existingContainerToken)
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, existingContainerToken)) {
                assertThat(status).isEqualTo(Status.ARRIVED)
                assertThat(vendorStatus).isEqualTo("Arrived")
                assertThat(trackingCode).isEqualTo(TRACKING_CODE)
                assertThat(arrivedAt).isEqualTo(ARRIVED_AT)
                assertThat(countingStartedAt).isEqualTo(COUNTING_STARTED_AT)
                assertThat(receivedAt).isEqualTo(RECEIVED_AT)
                assertThat(stowedAt).isEqualTo(STOWED_AT)
                assertThat(containerNumber).isEqualTo(CONTAINER_NUMBER)
                assertThat(containerType).isEqualTo(ContainerType.BOX)
            }
        }
    }

    @Test
    fun `stowed update adds stowedAt and keeps the receivedAt stored while receiving`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.RECEIVING,
                    vendorStatus = "Stowing",
                    receivedAt = RECEIVED_AT,
                ),
            ),
        ).getValue(EXTERNAL_CONTAINER_ID)

        createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.STOWED,
                    vendorStatus = "Completed",
                    receivedAt = null,
                    stowedAt = STOWED_AT,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, containerToken)) {
                assertThat(status).isEqualTo(Status.STOWED)
                assertThat(receivedAt).isEqualTo(RECEIVED_AT)
                assertThat(stowedAt).isEqualTo(STOWED_AT)
            }
        }
    }

    @Test
    fun `stowed update clears a stored receivedAt that is the stow time`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.STOWED,
                    vendorStatus = "Completed",
                    receivedAt = STOWED_AT,
                ),
            ),
        ).getValue(EXTERNAL_CONTAINER_ID)

        createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.STOWED,
                    vendorStatus = "Completed",
                    receivedAt = null,
                    stowedAt = STOWED_AT,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, containerToken)) {
                assertThat(receivedAt).isNull()
                assertThat(stowedAt).isEqualTo(STOWED_AT)
            }
        }
    }

    @Test
    fun `a soft-deleted container with the same contents is not matched to a vendor container`() {
        val inboundShipmentToken = seedInboundShipment()
        val deletedContainerToken = seedContainerWithItem(inboundShipmentToken, deletedAt = DELETED_AT)

        val tokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertThat(tokensByExternalContainerId.getValue(EXTERNAL_CONTAINER_ID)).isNotEqualTo(deletedContainerToken)
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, deletedContainerToken)) {
                assertThat(externalContainerId).isNull()
                assertThat(deletedAt).isEqualTo(DELETED_AT)
            }
        }
    }

    @Test
    fun `a container the vendor stops returning is soft-deleted with its items`() {
        clock.setNow(SYNCED_AT)
        val inboundShipmentToken = seedInboundShipment()
        val keptContainerToken = seedContainerWithItem(
            inboundShipmentToken = inboundShipmentToken,
            externalContainerId = EXTERNAL_CONTAINER_ID,
        )
        val droppedContainerToken = seedContainerWithItem(
            inboundShipmentToken = inboundShipmentToken,
            externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
            containerNumber = OTHER_CONTAINER_NUMBER,
        )

        createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(getStoredInboundShipmentContainer(session, droppedContainerToken).deletedAt)
                .isEqualTo(SYNCED_AT)
            assertThat(liveContainerTokens(session, inboundShipmentToken)).containsExactly(keptContainerToken)
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = inboundShipmentToken,
                ).map { it.inboundShipmentContainerToken },
            ).containsExactly(keptContainerToken)
        }
    }

    @Test
    fun `a soft-deleted container whose vendor id comes back is restored instead of inserted`() {
        val inboundShipmentToken = seedInboundShipment()
        val deletedContainerToken = seedContainerWithItem(
            inboundShipmentToken = inboundShipmentToken,
            externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
            containerNumber = OTHER_CONTAINER_NUMBER,
            deletedAt = DELETED_AT,
        )

        val tokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    containerNumber = OTHER_CONTAINER_NUMBER,
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertThat(tokensByExternalContainerId.getValue(OTHER_EXTERNAL_CONTAINER_ID)).isEqualTo(deletedContainerToken)
        transactor.callPrimaryReadOnly { session ->
            assertThat(liveContainerTokens(session, inboundShipmentToken)).containsExactly(deletedContainerToken)
        }
    }

    @Test
    fun `an older vendor status leaves a receiving box unchanged and live`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedExistingInboundShipmentContainer(inboundShipmentToken, status = Status.RECEIVING)

        val tokensByExternalContainerId = createOrUpdate(
            inboundShipmentToken,
            listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = Status.AWAITING,
                    vendorStatus = "Awaiting Arrival",
                    trackingCode = UPDATED_TRACKING_CODE,
                ),
            ),
        )

        assertThat(tokensByExternalContainerId).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            with(getStoredInboundShipmentContainer(session, containerToken)) {
                assertThat(status).isEqualTo(Status.RECEIVING)
                assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
                assertThat(trackingCode).isEqualTo(TRACKING_CODE)
                assertThat(deletedAt).isNull()
            }
        }
    }

    private fun seedContainerWithItem(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        externalContainerId: String? = null,
        containerNumber: Int = CONTAINER_NUMBER,
        deletedAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> {
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = containerNumber,
            externalContainerId = externalContainerId,
            deletedAt = deletedAt,
        )
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
        )
        return containerToken
    }

    private fun createOrUpdate(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): Map<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> =
        transactor.callPrimary { session ->
            fulfillmentInboundShipmentContainerWriter.createOrUpdate(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                vendorContainers = vendorContainers,
            )
        }

    private fun seedInboundShipment(): Token<FULFILLMENT_INBOUND_SHIPMENT> =
        fulfillmentInboundShipmentDbSeeder.seed()

    private fun seedExistingInboundShipmentContainer(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        status: Status,
        trackingCode: String? = TRACKING_CODE,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> =
        fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = CONTAINER_NUMBER,
            status = status,
            trackingCode = trackingCode,
            externalContainerId = EXTERNAL_CONTAINER_ID,
            vendorStatus = VENDOR_STATUS,
        )

    private fun liveContainerTokens(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): List<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> =
        FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
        ).map { it.token }

    private fun getStoredInboundShipmentContainer(
        session: ReadSession,
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    ): DbFulfillmentInboundShipmentContainer {
        return FulfillmentInboundShipmentContainerQueries.findByToken(
            session = session,
            token = inboundShipmentContainerToken,
        )
    }
}
