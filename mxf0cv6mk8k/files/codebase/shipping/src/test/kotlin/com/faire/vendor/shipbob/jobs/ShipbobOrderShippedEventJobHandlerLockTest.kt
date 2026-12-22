package com.faire.vendor.shipbob.jobs

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shipments.backend_views.DbShippingBrandOrderView
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShippedEvent
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostFetcher
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCreationContextLoader
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentTrackingSyncChecker
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayload
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadShipment
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SECOND_SHIPMENT_ID = 66666

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobOrderShippedEventJobHandlerLockTest {
    private val fulfillmentShipmentEventsService = mockk<FulfillmentShipmentEventsService>(relaxed = true)
    private val shipbobShipmentCostFetcher = mockk<ShipbobShipmentCostFetcher>(relaxed = true)
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val transactor = mockk<Transactor>()
    private val jobLocker = mockk<JobLocker>()
    private val replicaReadSession = mockk<ReadSession>()
    private val primaryReadSession = mockk<ReadSession>()

    private val shipbobFulfillmentShipmentCreator = ShipbobFulfillmentShipmentCreator(
        fulfillmentShipmentEventsService = fulfillmentShipmentEventsService,
        transactor = transactor,
    )

    private val handler = ShipbobOrderShippedEventJobHandler(
        shipbobFulfillmentShipmentCreator = shipbobFulfillmentShipmentCreator,
        shipbobShipmentCreationContextLoader = ShipbobShipmentCreationContextLoader(transactor = transactor),
        shipbobShipmentTrackingSyncChecker = ShipbobShipmentTrackingSyncChecker(
            fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
        ),
        shipbobShipmentCostFetcher = shipbobShipmentCostFetcher,
        transactor = transactor,
        jobLocker = jobLocker,
    )

    private val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
    private val fulfillmentOrderToken = Token.generate<TokenType.FULFILLMENT_ORDER>()
    private val brandOrderToken = Token.generate<TokenType.BRAND_ORDER>()
    private val brandToken = Token.generate<TokenType.BRAND>()

    private val shipmentId = 55555
    private val job = ShipbobOrderShippedEventJob(
        event = ShipbobShippedEvent(
            createShipbobOrderShippedPayload(
                referenceId = fulfillmentRequestToken.id,
                shipments = listOf(createShipbobOrderShippedPayloadShipment(id = shipmentId)),
            ),
        ),
        shipmentCosts = mapOf(shipmentId to ShipbobShipmentCost(amount = 10.0, currencyCode = "USD", surcharges = listOf())),
    )

    @BeforeEach
    fun setUp() {
        mockkObject(FulfillmentRequestQueries)
        mockkObject(FulfillmentShipmentQueries)
        mockkObject(ShippingAddressQueries)
        mockkObject(ShippingBrandOrderViewQueries)

        every { FulfillmentRequestQueries.findByTokenOrNull(primaryReadSession, fulfillmentRequestToken) } returns
            mockk<DbFulfillmentRequest> {
                every { fulfillmentOrderToken } returns this@ShipbobOrderShippedEventJobHandlerLockTest.fulfillmentOrderToken
            }
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns true

        val shippingAddressToken = Token.generate<ADDRESS>()
        val dbFulfillmentRequest = mockk<DbFulfillmentRequest>()
        every { dbFulfillmentRequest.sourceOrderReferenceId } returns brandOrderToken.id
        every { dbFulfillmentRequest.externalOrderId } returns null
        every { dbFulfillmentRequest.shippingAddressToken } returns shippingAddressToken
        every { FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken) } returns dbFulfillmentRequest
        every { ShippingAddressQueries.findByTokenOrNull(any(), shippingAddressToken) } returns null

        val brandOrder = mockk<DbShippingBrandOrderView>()
        every { brandOrder.brandToken } returns brandToken
        every { ShippingBrandOrderViewQueries.findByToken(any(), brandOrderToken) } returns brandOrder

        every { FulfillmentShipmentQueries.findLinkedByFulfillmentRequestToken(any(), fulfillmentRequestToken) } returns listOf()

        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            firstArg<(ReadSession) -> Any>().invoke(replicaReadSession)
        }
        every { transactor.callPrimaryReadOnly<Any>(any(), any()) } answers {
            secondArg<(ReadSession) -> Any>().invoke(primaryReadSession)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentRequestQueries)
        unmockkObject(FulfillmentShipmentQueries)
        unmockkObject(ShippingAddressQueries)
        unmockkObject(ShippingBrandOrderViewQueries)
    }

    @Test
    fun `lock name is scoped to fulfillment request token`() {
        assertThat(ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken))
            .isEqualTo("shipbob-fulfillment-shipment-create-${fulfillmentRequestToken.id}")
    }

    @Test
    fun `returns done when shipment create lock is acquired`() {
        every { jobLocker.getLockAndDoWork(any(), any(), any(), any()) } answers {
            val work = arg<(JobLocker.LockRefresher) -> JobRun>(3)
            work(mockk(relaxed = true))
        }

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(result.retry).isFalse()
    }

    @Test
    fun `skips shipment linked on primary after loading replica context`() {
        val existingShipment = mockk<DbFulfillmentShipment>()
        every { existingShipment.externalShipmentId } returns shipmentId.toString()
        every {
            FulfillmentShipmentQueries.findLinkedByFulfillmentRequestToken(primaryReadSession, fulfillmentRequestToken)
        } returns listOf(existingShipment)
        every { jobLocker.getLockAndDoWork(any(), any(), any(), any()) } answers {
            val work = arg<(JobLocker.LockRefresher) -> JobRun>(3)
            work(mockk(relaxed = true))
        }

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "No new ShipBob shipments to create for ${fulfillmentRequestToken.id}: every box is already linked",
        )
    }

    @Test
    fun `creates shipment for fulfillment-order-referenced request without brand order gates`() {
        val dbFulfillmentRequest = mockk<DbFulfillmentRequest>()
        every { dbFulfillmentRequest.sourceOrderReferenceId } returns fulfillmentOrderToken.id
        every { dbFulfillmentRequest.externalOrderId } returns null
        every {
            FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken)
        } returns dbFulfillmentRequest
        every {
            ShippingBrandOrderViewQueries.findByToken(any<ReadSession>(), any<Token<TokenType.BRAND_ORDER>>())
        } throws IllegalStateException("brand order lookup")
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns false
        val createdExternalShipmentIds = mutableListOf<String>()
        every {
            fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = any(),
                shipment = any(),
            )
        } answers {
            createdExternalShipmentIds.add(thirdArg<ShippedFulfillmentShipment>().externalShipmentId)
            Token.generate<TokenType.FULFILLMENT_SHIPMENT>()
        }
        every { jobLocker.getLockAndDoWork(any(), any(), any(), any()) } answers {
            val work = arg<(JobLocker.LockRefresher) -> JobRun>(3)
            work(mockk(relaxed = true))
        }

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(createdExternalShipmentIds).containsExactly(shipmentId.toString())
    }

    @Test
    fun `skips brand-order-referenced request when backend refuses shipment for brand order state`() {
        assertSkipsWhenBackendRefusesShipmentForBrandOrderState()
    }

    @Test
    fun `skips fulfillment-order-referenced request when backend refuses shipment for brand order state`() {
        val dbFulfillmentRequest = mockk<DbFulfillmentRequest>()
        every { dbFulfillmentRequest.sourceOrderReferenceId } returns fulfillmentOrderToken.id
        every { dbFulfillmentRequest.externalOrderId } returns null
        every {
            FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken)
        } returns dbFulfillmentRequest

        assertSkipsWhenBackendRefusesShipmentForBrandOrderState()
    }

    @Test
    fun `continues creating remaining shipments when backend refuses an earlier shipment for brand order state`() {
        val dbFulfillmentRequest = mockk<DbFulfillmentRequest>()
        every { dbFulfillmentRequest.sourceOrderReferenceId } returns fulfillmentOrderToken.id
        every { dbFulfillmentRequest.externalOrderId } returns null
        every {
            FulfillmentRequestQueries.findByToken(any(), fulfillmentRequestToken)
        } returns dbFulfillmentRequest
        val refusalDetail = "brand order ${brandOrderToken.id} in state CANCELED"
        val backendRejection = ApiException.externalException(
            statusCode = 400,
            message = "FBF shipment creation refused for $refusalDetail (fulfillment order ${fulfillmentOrderToken.id})",
        )
        val createdExternalShipmentIds = mutableListOf<String>()
        every {
            fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = any(),
                shipment = any(),
            )
        } answers {
            val shipment = thirdArg<ShippedFulfillmentShipment>()
            if (shipment.externalShipmentId == shipmentId.toString()) {
                throw backendRejection
            }
            createdExternalShipmentIds.add(shipment.externalShipmentId)
            Token.generate<TokenType.FULFILLMENT_SHIPMENT>()
        }
        every { jobLocker.getLockAndDoWork(any(), any(), any(), any()) } answers {
            val work = arg<(JobLocker.LockRefresher) -> JobRun>(3)
            work(mockk(relaxed = true))
        }
        val twoShipmentJob = ShipbobOrderShippedEventJob(
            event = ShipbobShippedEvent(
                createShipbobOrderShippedPayload(
                    referenceId = fulfillmentRequestToken.id,
                    shipments = listOf(
                        createShipbobOrderShippedPayloadShipment(id = shipmentId),
                        createShipbobOrderShippedPayloadShipment(id = SECOND_SHIPMENT_ID),
                    ),
                ),
            ),
            shipmentCosts = mapOf(
                shipmentId to ShipbobShipmentCost(amount = 10.0, currencyCode = "USD", surcharges = listOf()),
                SECOND_SHIPMENT_ID to ShipbobShipmentCost(amount = 12.0, currencyCode = "USD", surcharges = listOf()),
            ),
        )

        val result = handler.handle(twoShipmentJob)

        assertThat(result.succeeded).isTrue()
        assertThat(createdExternalShipmentIds).containsExactly(SECOND_SHIPMENT_ID.toString())
    }

    private fun assertSkipsWhenBackendRefusesShipmentForBrandOrderState() {
        val backendRejection = ApiException.externalException(
            statusCode = 400,
            message = "FBF shipment creation refused for brand order ${brandOrderToken.id} in state CANCELED " +
                "(fulfillment order ${fulfillmentOrderToken.id})",
        )
        every {
            fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = any(),
                shipment = any(),
            )
        } throws backendRejection
        every { jobLocker.getLockAndDoWork(any(), any(), any(), any()) } answers {
            val work = arg<(JobLocker.LockRefresher) -> JobRun>(3)
            work(mockk(relaxed = true))
        }

        val result = handler.handle(job)

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "Backend refused ShipBob shipment $shipmentId for fulfillment request ${fulfillmentRequestToken.id}: " +
                backendRejection.message,
        )
    }

    @Test
    fun `returns tryLater when shipment create lock is not acquired`() {
        every { jobLocker.getLockAndDoWork(any(), any(), any(), any()) } answers {
            val handleNotAcquired = arg<(String) -> JobRun>(2)
            handleNotAcquired("held")
        }

        val result = handler.handle(job)

        assertThat(result.retry).isTrue()
        assertThat(result.message).contains("ShipBob shipment create lock held for ${fulfillmentRequestToken.id}")
    }
}
