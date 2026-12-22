package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.fedex.FedExAssociatedShipmentsResponse
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult
import com.faire.proto.fedex.TrackingNumberInfo
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.backend_views.MigratingShipmentViewQueries
import com.faire.shipments.service.MultiParcelLookupShipment
import com.faire.shipments.service.MultiParcelShipmentAssociatedShipmentLookupService
import com.faire.vendor.fedex.FedExTrackApiClient
import com.faire.vendor.fedex.FedExTrackDataService
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class MultiParcelShipmentAssociatedShipmentLookupServiceTest {
    private val fedExTrackApiClient: FedExTrackApiClient = mockk(relaxed = true)
    private val fedExTrackDataService: FedExTrackDataService = mockk(relaxed = true)
    private val session: WriteSession = mockk(relaxed = true)
    private val transactor: Transactor = mockk(relaxed = true)
    private val dbShipmentTrackerAssociationFactory: DbShipmentTrackerAssociation.Factory = mockk(relaxed = true)
    private val clock = mockk<Clock>(relaxed = true)

    private val service = MultiParcelShipmentAssociatedShipmentLookupService(
        fedExTrackApiClient = fedExTrackApiClient,
        fedExTrackDataService = fedExTrackDataService,
        dbShipmentTrackerAssociationFactory = dbShipmentTrackerAssociationFactory,
        transactor = transactor,
        clock = clock,
    )

    private val shipmentToken = "shipment_12345".toToken<SHIPMENT>()
    private val trackingCode = "123456789012"
    private val masterTrackingCode = "MASTER123456"
    private val associatedTrackingCode1 = "ASSOC123456"
    private val associatedTrackingCode2 = "ASSOC789012"

    private lateinit var dbShipmentView: DbShippingShipmentView

    @BeforeEach
    fun setup() {
        mockkObject(MigratingShipmentViewQueries)
        mockkObject(ShipmentTrackerAssociationQueries)

        dbShipmentView = mockk<DbShippingShipmentView>(relaxed = true) {
            every { trackingCode } returns this@MultiParcelShipmentAssociatedShipmentLookupServiceTest.trackingCode
            every { provider } returns ShipmentCarrier.FEDEX
        }

        every {
            transactor.callReplicaReadOnly<Any?>(any())
        } answers {
            val lambda = firstArg<(Any) -> Any?>()
            lambda(session)
        }
        every {
            transactor.callPrimaryReadOnly<Any?>(any(), any())
        } answers {
            val lambda = secondArg<(Any) -> Any?>()
            lambda(session)
        }
        every { transactor.callPrimary<Any?>(any(), any()) } answers {
            val lambda = secondArg<(WriteSession) -> Any?>()
            lambda(session)
        }

        every {
            ShipmentTrackerAssociationQueries.findByMasterTrackingCodeAndCarrier(any(), any(), any(), any())
        } returns listOf()

        every {
            ShipmentTrackerAssociationQueries.findMasterByChildAndCarrier(any(), any(), any(), any())
        } returns null

        every { clock.currentDateTime() } returns DateTime(2024, 6, 1, 12, 0, 0)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MigratingShipmentViewQueries)
        unmockkObject(ShipmentTrackerAssociationQueries)
    }

    @Test
    fun `getAssociatedTrackingCodes returns associated tracking codes successfully`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode

        val associatedResponse = createAssociatedShipmentsResponse(
            masterTrackingCode = masterTrackingCode,
            associatedTrackingCodes = listOf(masterTrackingCode, associatedTrackingCode1, associatedTrackingCode2),
        )
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } returns associatedResponse

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).containsExactlyInAnyOrder(associatedTrackingCode1, associatedTrackingCode2)
    }

    @Test
    fun `getAssociatedTrackingCodes returns empty list when getMasterTrackingCode fails`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } throws Exception()

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes returns empty list when FedEx API call fails`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } throws RuntimeException("API error")

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes handles shipment not found`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } throws Exception()

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes handles no tracking code`() {
        val shipmentViewWithoutTracking = mockk<DbShippingShipmentView>(relaxed = true) {
            every { trackingCode } returns null
            every { provider } returns ShipmentCarrier.FEDEX
        }
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns shipmentViewWithoutTracking

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes handles no provider`() {
        every { dbShipmentView.provider } returns null
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes handles no STANDARD_MPS found`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns null

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes excludes master tracking code from results`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { dbShipmentTrackerAssociationFactory.create(any(), any(), any(), any()) } returns mockk()
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode

        val associatedResponse = createAssociatedShipmentsResponse(
            masterTrackingCode = masterTrackingCode,
            associatedTrackingCodes = listOf(masterTrackingCode, associatedTrackingCode1, associatedTrackingCode2),
        )
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } returns associatedResponse

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).containsExactlyInAnyOrder(associatedTrackingCode1, associatedTrackingCode2)
        assertThat(result).doesNotContain(masterTrackingCode)
    }

    @Test
    fun `getAssociatedTrackingCodes returns empty list when only master code exists`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode

        val associatedResponse = createAssociatedShipmentsResponse(
            masterTrackingCode = masterTrackingCode,
            associatedTrackingCodes = listOf(masterTrackingCode),
        )
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } returns associatedResponse

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes handles null response output`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode

        val associatedResponse = FedExAssociatedShipmentsResponse(output = null)
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } returns associatedResponse

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getAssociatedTrackingCodes returns empty when master tracking number not found`() {
        every { MigratingShipmentViewQueries.findByToken(session, shipmentToken) } returns dbShipmentView
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns null

        val result = service.getAssociatedTrackingCodes(shipmentToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `lookupAndPersistAssociatedTrackingCodes persists associations without reading shipments`() {
        every { MigratingShipmentViewQueries.findByToken(any(), any<Token<SHIPMENT>>()) } throws IllegalStateException()
        every { MigratingShipmentViewQueries.findByTokens(any(), any()) } throws IllegalStateException()
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } returns createAssociatedShipmentsResponse(
            masterTrackingCode = masterTrackingCode,
            associatedTrackingCodes = listOf(masterTrackingCode, associatedTrackingCode1, associatedTrackingCode2),
        )
        val persistedChildTrackingCodes = recordPersistedChildTrackingCodes()

        service.lookupAndPersistAssociatedTrackingCodes(
            listOf(MultiParcelLookupShipment(shipmentToken, ShipmentCarrier.FEDEX, trackingCode)),
        )

        assertThat(persistedChildTrackingCodes)
            .containsExactlyInAnyOrder(associatedTrackingCode1, associatedTrackingCode2)
    }

    @Test
    fun `lookupAndPersistAssociatedTrackingCodes skips non-FedEx shipments`() {
        every { fedExTrackDataService.getMasterTrackingNumber(trackingCode) } returns masterTrackingCode
        every { fedExTrackApiClient.getAssociatedShipments(masterTrackingCode) } returns createAssociatedShipmentsResponse(
            masterTrackingCode = masterTrackingCode,
            associatedTrackingCodes = listOf(associatedTrackingCode1),
        )
        val persistedChildTrackingCodes = recordPersistedChildTrackingCodes()

        service.lookupAndPersistAssociatedTrackingCodes(
            listOf(MultiParcelLookupShipment(shipmentToken, ShipmentCarrier.UPS, trackingCode)),
        )

        assertThat(persistedChildTrackingCodes).isEmpty()
    }

    private fun recordPersistedChildTrackingCodes(): List<String> {
        val persistedChildTrackingCodes = mutableListOf<String>()
        every { dbShipmentTrackerAssociationFactory.create(any(), any(), any(), any()) } answers {
            persistedChildTrackingCodes += arg<String>(3)
            mockk()
        }
        return persistedChildTrackingCodes
    }

    private fun createAssociatedShipmentsResponse(
        masterTrackingCode: String,
        associatedTrackingCodes: List<String>,
    ): FedExAssociatedShipmentsResponse {
        return FedExAssociatedShipmentsResponse(
            output = FedExAssociatedShipmentsResponse.AssociatedShipmentsOutput(
                completeTrackResults = listOf(
                    CompleteTrackResult(
                        trackingNumber = masterTrackingCode,
                        trackResults = associatedTrackingCodes.map { trackingCode ->
                            TrackResult(
                                trackingNumberInfo = TrackingNumberInfo(
                                    trackingNumber = trackingCode,
                                ),
                            )
                        },
                    ),
                ),
            ),
        )
    }
}
