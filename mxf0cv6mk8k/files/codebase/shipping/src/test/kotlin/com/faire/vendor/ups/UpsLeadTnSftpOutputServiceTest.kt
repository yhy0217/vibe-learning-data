package com.faire.vendor.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.sftp.FakeSftpClient
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.shipments.DbShipmentTrackerAssociation
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.ShipmentTrackerAssociationQueries
import com.faire.shipments.UpsLeadTnMultiParcelEvent
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.backend_views.MigratingShipmentViewQueries
import com.faire.shipments.factory.DbShipmentFactory
import com.faire.shipments.jobs.ups.QueueUpsCustomSolutionInputShipmentsJob
import com.faire.shipments.jobs.ups.UpsLeadTnPersistShipmentFamilyJob
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowIgnoredMetric
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowProcessedMetric
import com.faire.vendor.ups.metrics.UpsLeadTnOutputCsvRowRetryQueuedMetric
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnSftpOutputServiceTest {
    private val sftpClient = FakeSftpClient()
    private val env: Env = mockk(relaxed = true)
    private val transactor: Transactor = mockk()
    private val dbShipmentTrackerAssociationFactory: DbShipmentTrackerAssociation.Factory = mockk(relaxed = true)
    private val dbUpsSftpInputShipmentFactory: DbUpsSftpInputShipment.Factory = mockk(relaxed = true)
    private val dbUpsSftpLeadTnInputShipmentFactory: DbUpsSftpLeadTnInputShipment.Factory = mockk(relaxed = true)
    private val dbUpsSftpProcessedFileFactory: DbUpsSftpProcessedFile.Factory = mockk(relaxed = true)
    private val dbShipmentFactory: DbShipmentFactory = mockk(relaxed = true)
    private val eventPublisher: EventPublisher = mockk(relaxed = true)
    private val jobPublisher: JobPublisher = mockk(relaxed = true)
    private val readSession: ReadSession = mockk(relaxed = true)
    private val session: WriteSession = mockk(relaxed = true)
    private val now = DateTime(2024, 1, 15, 10, 0)

    private val createdShipmentRequests = mutableListOf<CreateShipmentsRpcRequest>()
    private val publishedEvents = mutableListOf<UpsLeadTnMultiParcelEvent>()
    private val publishedFamilyJobs = mutableListOf<UpsLeadTnPersistShipmentFamilyJob>()
    private val publishedQueueJobs = mutableListOf<QueueUpsCustomSolutionInputShipmentsJob>()
    private val queuedInputShipments = mutableListOf<Pair<String, Token<SHIPMENT>>>()
    private val queuedLeadTnRetryTrackingCodes = mutableListOf<String>()

    private val service = UpsLeadTnSftpOutputService(
        env = env,
        transactor = transactor,
        dbShipmentTrackerAssociationFactory = dbShipmentTrackerAssociationFactory,
        dbUpsSftpInputShipmentFactory = dbUpsSftpInputShipmentFactory,
        dbUpsSftpLeadTnInputShipmentFactory = dbUpsSftpLeadTnInputShipmentFactory,
        dbUpsSftpProcessedFileFactory = dbUpsSftpProcessedFileFactory,
        jobPublisher = jobPublisher,
        upsSftpClient = sftpClient,
    )

    private val shipmentFamilyPersister = UpsLeadTnShipmentFamilyPersister(
        transactor = transactor,
        dbShipmentFactory = dbShipmentFactory,
        eventPublisher = eventPublisher,
        jobPublisher = jobPublisher,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(MigratingShipmentViewQueries)
        mockkObject(UpsSftpLeadTnInputShipmentQueries)
        mockkObject(ShipmentTrackerAssociationQueries)
        mockkObject(UpsSftpInputShipmentQueries)
        every { transactor.callReplicaReadOnly<Any?>(any()) } answers {
            firstArg<(Any) -> Any?>().invoke(readSession)
        }
        every { transactor.callPrimary<Any?>(any(), any()) } answers {
            secondArg<(Any) -> Any?>().invoke(session)
        }
        every { MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(any(), any(), any()) } returns setOf()
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), any(), any()) } returns setOf()
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns null
        every { ShipmentTrackerAssociationQueries.findByMasterTrackingCodeAndCarrier(any(), any(), any(), any()) } returns listOf()
        every { UpsSftpInputShipmentQueries.findPendingByTrackingCodes(any(), any()) } returns listOf()
        every {
            dbUpsSftpLeadTnInputShipmentFactory.create(
                session = any(),
                trackingCode = any(),
                dueAt = any(),
                shipmentToken = any(),
                state = any(),
                isRetry = any(),
            )
        } answers {
            queuedLeadTnRetryTrackingCodes.add(secondArg())
            mockk(relaxed = true)
        }
        every { dbShipmentFactory.createShipments(any(), any()) } answers {
            createdShipmentRequests.add(secondArg())
            listOf(ShipmentEvent(token = "sh_created".toToken<SHIPMENT>(), version = 1))
        }
        every { eventPublisher.publish(any<UpsLeadTnMultiParcelEvent>()) } answers {
            publishedEvents.add(firstArg())
        }
        // publish is generic over MqJob (type-erased at runtime), so dispatch on the concrete type
        // in a single stub rather than per-type matchers that would collide.
        every { jobPublisher.publish(any<MqJob>()) } answers {
            when (val published = firstArg<MqJob>()) {
                is UpsLeadTnPersistShipmentFamilyJob -> publishedFamilyJobs.add(published)
                is QueueUpsCustomSolutionInputShipmentsJob -> publishedQueueJobs.add(published)
                else -> Unit
            }
        }
        every {
            dbUpsSftpInputShipmentFactory.create(
                session = any(),
                shipmentToken = any(),
                trackingCode = any(),
                dueAt = any(),
                state = any(),
            )
        } answers {
            queuedInputShipments.add(thirdArg<String>() to secondArg())
            mockk(relaxed = true)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MigratingShipmentViewQueries)
        unmockkObject(UpsSftpLeadTnInputShipmentQueries)
        unmockkObject(ShipmentTrackerAssociationQueries)
        unmockkObject(UpsSftpInputShipmentQueries)
        sftpClient.reset()
        createdShipmentRequests.clear()
        publishedEvents.clear()
        publishedFamilyJobs.clear()
        publishedQueueJobs.clear()
        queuedInputShipments.clear()
        queuedLeadTnRetryTrackingCodes.clear()
    }

    /**
     * Mirrors the job pipeline: [UpsLeadTnSftpOutputService.processFile] publishes a
     * [UpsLeadTnPersistShipmentFamilyJob] per family, whose handler calls
     * [UpsLeadTnShipmentFamilyPersister.persistShipmentFamily]. Runs both so behavioral assertions on the
     * shipping-owned writes stay meaningful end-to-end.
     */
    private fun processFileRunningFamilyJobs(fileName: String): Boolean {
        val result = service.processFile(fileName, now)
        publishedFamilyJobs.toList().forEach { shipmentFamilyPersister.persistShipmentFamily(it) }
        return result
    }

    @Test
    fun `processFile processes all valid rows`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001", "LEAD002,CHILD002"))

        val result = service.processFile("test.csv", now)

        assertThat(result).isTrue()
        assertThatMetric(UpsLeadTnOutputCsvRowProcessedMetric).withAnyLabels().hasCountOf(2)
        assertThatMetric(UpsLeadTnOutputCsvRowIgnoredMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `processFile skips rows where both tracking numbers are empty`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001", ","))

        val result = service.processFile("test.csv", now)

        assertThat(result).isTrue()
        assertThatMetric(UpsLeadTnOutputCsvRowProcessedMetric).withAnyLabels().hasCountOf(1)
        assertThatMetric(UpsLeadTnOutputCsvRowIgnoredMetric)
            .withLabels(UpsLeadTnOutputCsvRowIgnoredMetric.Labels.REASON withValue UpsLeadTnOutputCsvRowIgnoredMetric.Reason.BOTH_VALUES_EMPTY)
            .hasCountOf(1)
    }

    @Test
    fun `processFile queues LeadTN input retry when lead tracking number is missing`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001", ",CHILD002"))

        val result = service.processFile("test.csv", now)

        assertThat(result).isTrue()
        assertThat(queuedLeadTnRetryTrackingCodes).containsExactly("CHILD002")
        assertThatMetric(UpsLeadTnOutputCsvRowRetryQueuedMetric)
            .withLabels(
                UpsLeadTnOutputCsvRowRetryQueuedMetric.Labels.MISSING_FIELD withValue
                    UpsLeadTnOutputCsvRowRetryQueuedMetric.MissingField.LEAD_TRACKING_NUMBER,
            )
            .hasCountOf(1)
    }

    @Test
    fun `processFile queues LeadTN input retry when child tracking number is missing`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001", "LEAD002,"))

        val result = service.processFile("test.csv", now)

        assertThat(result).isTrue()
        assertThat(queuedLeadTnRetryTrackingCodes).containsExactly("LEAD002")
        assertThatMetric(UpsLeadTnOutputCsvRowRetryQueuedMetric)
            .withLabels(
                UpsLeadTnOutputCsvRowRetryQueuedMetric.Labels.MISSING_FIELD withValue
                    UpsLeadTnOutputCsvRowRetryQueuedMetric.MissingField.CHILD_TRACKING_NUMBER,
            )
            .hasCountOf(1)
    }

    @Test
    fun `processFile returns false when required columns are missing`() {
        sftpClient.put("/LeadTN/test.csv", "Lead Tracking Number\nLEAD001")

        val result = service.processFile("test.csv", now)

        assertThat(result).isFalse()
        assertThatMetric(UpsLeadTnOutputCsvRowProcessedMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(UpsLeadTnOutputCsvRowIgnoredMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `processFile returns false when file is not found on SFTP`() {
        val result = service.processFile("test.csv", now)

        assertThat(result).isFalse()
    }

    @Test
    fun `processFile returns false when a row throws an exception`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every {
            UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any())
        } throws RuntimeException("DB error")

        val result = service.processFile("test.csv", now)

        assertThat(result).isFalse()
    }

    @Test
    fun `createShipmentFromReference threads fulfillmentMethod and isShipWithFaire from reference`() {
        val referenceShipmentToken = "sh_reference".toToken<SHIPMENT>()
        val childShipmentToken = "sh_child".toToken<SHIPMENT>()

        val referenceShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns referenceShipmentToken
            every { version } returns 1
            every { createdAt } returns now
            every { isShipWithFaire } returns true
            every { labelPurchasedBy } returns Shipment.LabelPurchasedBy.FAIRE
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
            every { brandOwnerToken() } returns null
            every { originAddressToken } returns null
            every { destinationAddressToken } returns null
        }
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }

        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))

        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord

        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("LEAD001"), any())
        } returns setOf(referenceShipment)

        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any())
        } returns setOf()

        every { dbShipmentFactory.createShipments(any(), any()) } answers {
            createdShipmentRequests.add(secondArg())
            listOf(ShipmentEvent(token = childShipmentToken, version = 1))
        }

        processFileRunningFamilyJobs("test.csv")

        assertThat(createdShipmentRequests).hasSize(1)
        val shipment = createdShipmentRequests.single().shipments.single()
        assertThat(shipment.isShipWithFaire).isTrue()
        assertThat(shipment.fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.THIRD_PARTY_BILLING)
        assertThat(shipment.trackingCode).isEqualTo("CHILD001")
        assertThat(shipment.provider).isEqualTo(ShipmentCarrier.UPS.easyPostName)
        assertThat(publishedEvents).hasSize(1)
        assertThat(publishedEvents.single().newShipmentEvents.single().token).isEqualTo(childShipmentToken)
    }

    @Test
    fun `createShipmentFromReference uses retailerCurrency from reference not brandCurrency`() {
        val referenceShipmentToken = "sh_reference".toToken<SHIPMENT>()
        val childShipmentToken = "sh_child".toToken<SHIPMENT>()

        val referenceShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns referenceShipmentToken
            every { version } returns 1
            every { createdAt } returns now
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
            every { brandCurrency } returns CurrencyUnit.GBP
            every { retailerCurrency } returns CurrencyUnit.USD
            every { brandOwnerToken() } returns null
            every { originAddressToken } returns null
            every { destinationAddressToken } returns null
        }
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }

        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))

        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord

        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("LEAD001"), any())
        } returns setOf(referenceShipment)

        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any())
        } returns setOf()

        every { dbShipmentFactory.createShipments(any(), any()) } answers {
            createdShipmentRequests.add(secondArg())
            listOf(ShipmentEvent(token = childShipmentToken, version = 1))
        }

        processFileRunningFamilyJobs("test.csv")

        assertThat(createdShipmentRequests).hasSize(1)
        val request = createdShipmentRequests.single()
        assertThat(request.retailerCurrency).isEqualTo(CurrencyUnit.USD.code)
        assertThat(request.brandCurrency).isEqualTo(CurrencyUnit.GBP.code)
    }

    @Test
    fun `processFile skips shipment creation when no input record found`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns null

        val result = processFileRunningFamilyJobs("test.csv")

        assertThat(result).isTrue()
        assertThat(createdShipmentRequests).isEmpty()
        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `processFile does not publish event when sibling shipment already exists`() {
        val inputShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns "sh_reference".toToken<SHIPMENT>()
            every { createdAt } returns now.minusDays(1)
        }
        val childShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns "sh_child".toToken<SHIPMENT>()
            every { createdAt } returns now
        }
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }

        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("LEAD001"), any()) } returns setOf(inputShipment)
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any()) } returns setOf(childShipment)

        val result = processFileRunningFamilyJobs("test.csv")

        assertThat(result).isTrue()
        assertThat(createdShipmentRequests).isEmpty()
        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `processFile publishes event with only newly created sibling shipment`() {
        val inputShipmentToken = "sh_reference".toToken<SHIPMENT>()
        val childShipmentToken = "sh_child".toToken<SHIPMENT>()
        val inputShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns inputShipmentToken
            every { createdAt } returns now.minusDays(1)
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
            every { brandOwnerToken() } returns null
            every { originAddressToken } returns null
            every { destinationAddressToken } returns null
        }
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }

        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord
        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("LEAD001"), any())
        } returns setOf(inputShipment)
        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any())
        } returns setOf()
        every {
            dbShipmentFactory.createShipments(any(), any())
        } returns listOf(ShipmentEvent(token = childShipmentToken, version = 1))

        val result = processFileRunningFamilyJobs("test.csv")

        assertThat(result).isTrue()
        assertThat(publishedEvents).hasSize(1)
        assertThat(publishedEvents.single().inputShipmentToken).isEqualTo(inputShipmentToken)
        assertThat(publishedEvents.single().newShipmentEvents.map { it.token }).containsExactly(childShipmentToken)
    }

    @Test
    fun `processFile normalizes tracking codes from CSV`() {
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }
        val inputShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns "sh_reference".toToken<SHIPMENT>()
            every { createdAt } returns now.minusDays(1)
            every { brandOwnerToken() } returns null
            every { originAddressToken } returns null
            every { destinationAddressToken } returns null
        }
        val queriedTrackingCodes = mutableListOf<String>()
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), any(), any()) } answers {
            queriedTrackingCodes.add(secondArg())
            if (secondArg<String>() == "LEAD001") setOf(inputShipment) else setOf()
        }

        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD-001,CHILD 001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord

        val result = service.processFile("test.csv", now)

        assertThat(result).isTrue()
        assertThat(queriedTrackingCodes).contains("LEAD001", "CHILD001")
        assertThat(queriedTrackingCodes).doesNotContain("LEAD-001", "CHILD 001")
    }

    @Test
    fun `processFile does not publish a queue job when no input record found`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns null

        processFileRunningFamilyJobs("test.csv")

        assertThat(publishedQueueJobs).isEmpty()
    }

    @Test
    fun `processFile publishes a queue job carrying resolved shipment tokens per child`() {
        val childShipmentToken = "sh_child".toToken<SHIPMENT>()
        val inputShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns "sh_reference".toToken<SHIPMENT>()
            every { createdAt } returns now.minusDays(1)
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
            every { brandOwnerToken() } returns null
            every { originAddressToken } returns null
            every { destinationAddressToken } returns null
        }
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }

        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("LEAD001"), any()) } returns setOf(inputShipment)
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any()) } returns setOf()
        every {
            dbShipmentFactory.createShipments(any(), any())
        } returns listOf(ShipmentEvent(token = childShipmentToken, version = 1))

        processFileRunningFamilyJobs("test.csv")

        assertThat(publishedQueueJobs).hasSize(1)
        val job = publishedQueueJobs.single()
        assertThat(job.nowMillis).isEqualTo(now.millis)
        assertThat(job.entries.single { it.trackingCode == "CHILD001" }.shipmentTokens)
            .containsExactly(childShipmentToken)
    }

    @Test
    fun `queueCustomSolutionInputShipments creates input shipments for entries with tokens`() {
        val token = "sh_child".toToken<SHIPMENT>()
        val job = QueueUpsCustomSolutionInputShipmentsJob(
            nowMillis = now.millis,
            entries = listOf(QueueUpsCustomSolutionInputShipmentsJob.Entry("CHILD001", listOf(token))),
        )

        service.queueCustomSolutionInputShipments(job)

        assertThat(queuedInputShipments).containsExactly("CHILD001" to token)
    }

    @Test
    fun `queueCustomSolutionInputShipments skips tracking codes already queued`() {
        val token = "sh_child".toToken<SHIPMENT>()
        val existing = mockk<DbUpsSftpInputShipment>(relaxed = true) {
            every { trackingCode } returns "CHILD001"
        }
        every { UpsSftpInputShipmentQueries.findPendingByTrackingCodes(any(), any()) } returns listOf(existing)
        val job = QueueUpsCustomSolutionInputShipmentsJob(
            nowMillis = now.millis,
            entries = listOf(QueueUpsCustomSolutionInputShipmentsJob.Entry("CHILD001", listOf(token))),
        )

        service.queueCustomSolutionInputShipments(job)

        assertThat(queuedInputShipments).isEmpty()
    }

    @Test
    fun `queueCustomSolutionInputShipments skips entries without shipment tokens`() {
        val job = QueueUpsCustomSolutionInputShipmentsJob(
            nowMillis = now.millis,
            entries = listOf(QueueUpsCustomSolutionInputShipmentsJob.Entry("CHILD001", listOf())),
        )

        service.queueCustomSolutionInputShipments(job)

        assertThat(queuedInputShipments).isEmpty()
    }

    @Test
    fun `processFile publishes a persist-shipment-family job carrying the resolved input shipment`() {
        val inputShipmentToken = "sh_reference".toToken<SHIPMENT>()
        val inputShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns inputShipmentToken
            every { createdAt } returns now.minusDays(1)
            every { isShipWithFaire } returns true
            every { fulfillmentMethod } returns Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
            every { brandCurrency } returns CurrencyUnit.GBP
            every { retailerCurrency } returns CurrencyUnit.USD
            every { brandOwnerToken() } returns null
            every { originAddressToken } returns null
            every { destinationAddressToken } returns null
        }
        val inputRecord = mockk<DbUpsSftpLeadTnInputShipment>(relaxed = true) {
            every { trackingCode } returns "LEAD001"
            every { shipmentToken } returns null
        }
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns inputRecord
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("LEAD001"), any()) } returns setOf(inputShipment)
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any()) } returns setOf()

        service.processFile("test.csv", now)

        assertThat(publishedFamilyJobs).hasSize(1)
        val job = publishedFamilyJobs.single()
        assertThat(job.leadTrackingNumberFromCsv).isEqualTo("LEAD001")
        assertThat(job.childTrackingNumbers).containsExactly("CHILD001")
        assertThat(job.nowMillis).isEqualTo(now.millis)
        val resolved = job.resolved!!
        assertThat(resolved.inputTrackingNumber).isEqualTo("LEAD001")
        assertThat(resolved.inputShipment.token).isEqualTo(inputShipmentToken)
        assertThat(resolved.inputShipment.fulfillmentMethodName)
            .isEqualTo(Shipment.FulfillmentMethod.THIRD_PARTY_BILLING.name)
        assertThat(resolved.inputShipment.brandCurrencyCode).isEqualTo(CurrencyUnit.GBP.code)
        assertThat(resolved.inputShipment.retailerCurrencyCode).isEqualTo(CurrencyUnit.USD.code)
    }

    @Test
    fun `processFile does not publish a persist-shipment-family job when no input record found`() {
        sftpClient.put("/LeadTN/test.csv", csvWith("LEAD001,CHILD001"))
        every { UpsSftpLeadTnInputShipmentQueries.findMostRecentSentByTrackingCodes(any(), any(), any()) } returns null

        service.processFile("test.csv", now)

        // Tracker associations are written in the process path; with nothing to create there is no
        // shipping-routed work, so no persist-shipment-family job is published.
        assertThat(publishedFamilyJobs).isEmpty()
    }

    @Test
    fun `persistShipmentFamily creates a shipment when neither the snapshot nor the live lookup has one`() {
        shipmentFamilyPersister.persistShipmentFamily(persistShipmentFamilyJob())

        assertThat(createdShipmentRequests).hasSize(1)
        assertThat(createdShipmentRequests.single().shipments.single().trackingCode).isEqualTo("CHILD001")
    }

    @Test
    fun `persistShipmentFamily does not recreate a shipment that already exists on redelivery`() {
        // The fetch-time snapshot is empty for CHILD001, but a prior delivery already created its
        // shipment; the live lookup observes it and skips re-creation.
        val existingChildShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns "sh_child".toToken<SHIPMENT>()
            every { createdAt } returns now
        }
        every {
            MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), eq("CHILD001"), any())
        } returns setOf(existingChildShipment)

        shipmentFamilyPersister.persistShipmentFamily(persistShipmentFamilyJob())

        assertThat(createdShipmentRequests).isEmpty()
        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `persistShipmentFamily skips the live lookup when the snapshot already resolved a shipment`() {
        val liveLookupTrackingCodes = recordLiveLookups()
        val job = persistShipmentFamilyJob(
            existingShipmentTokensByTrackingNumber = mapOf("CHILD001" to listOf("sh_child".toToken<SHIPMENT>())),
        )

        shipmentFamilyPersister.persistShipmentFamily(job)

        assertThat(createdShipmentRequests).isEmpty()
        assertThat(publishedEvents).isEmpty()
        assertThat(liveLookupTrackingCodes).isEmpty()
    }

    @Test
    fun `persistShipmentFamily bounds the live lookup to the window since the family was fetched`() {
        val liveLookupCutoffs = mutableListOf<DateTime>()
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), any(), any()) } answers {
            liveLookupCutoffs.add(thirdArg())
            setOf()
        }

        shipmentFamilyPersister.persistShipmentFamily(persistShipmentFamilyJob())

        assertThat(liveLookupCutoffs).containsExactly(now)
    }

    @Test
    fun `persistShipmentFamily does not recreate a shipment whose tracking code was only just updated`() {
        // A long-lived shipment re-tracked to CHILD001 after the snapshot: absent from the snapshot,
        // so the indexed exact match on the six-month window must catch it.
        val reTrackedShipment = mockk<DbShippingShipmentView>(relaxed = true) {
            every { token } returns "sh_child".toToken<SHIPMENT>()
            every { createdAt } returns now.minusMonths(4)
        }
        every {
            MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(any(), eq("CHILD001"), any())
        } returns setOf(reTrackedShipment)

        shipmentFamilyPersister.persistShipmentFamily(persistShipmentFamilyJob())

        assertThat(createdShipmentRequests).isEmpty()
        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `listPendingFiles returns nothing in an environment that may not reach UPS SFTP`() {
        // Regression: prerelease is not `isStagingOnly`, so the previous guard let it connect to the
        // real ftp2.ups.com. listPendingFiles is the gateway — returning empty here keeps
        // processFile from touching SFTP too.
        every { env.name } returns Env.PRERELEASE
        sftpClient.put("/LeadTN/OUT-20240101.csv", csvWith("LEAD001,CHILD001"))

        assertThat(service.listPendingFiles()).isEmpty()
    }

    private fun recordLiveLookups(): List<String> {
        val trackingCodes = mutableListOf<String>()
        every { MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(any(), any(), any()) } answers {
            trackingCodes.add(secondArg())
            setOf()
        }
        every { MigratingShipmentViewQueries.findByNormalizedTrackingCode(any(), any(), any()) } answers {
            trackingCodes.add(secondArg())
            setOf()
        }
        return trackingCodes
    }

    private fun persistShipmentFamilyJob(
        existingShipmentTokensByTrackingNumber: Map<String, List<Token<SHIPMENT>>> = mapOf("CHILD001" to listOf()),
    ): UpsLeadTnPersistShipmentFamilyJob = UpsLeadTnPersistShipmentFamilyJob(
        leadTrackingNumberFromCsv = "LEAD001",
        childTrackingNumbers = listOf("CHILD001"),
        nowMillis = now.millis,
        resolved = UpsLeadTnPersistShipmentFamilyJob.ResolvedFamily(
            inputTrackingNumber = "LEAD001",
            inputShipment = UpsLeadTnPersistShipmentFamilyJob.InputShipment(
                token = "sh_reference".toToken<SHIPMENT>(),
                isShipWithFaire = false,
                fulfillmentMethodName = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING.name,
                brandCurrencyCode = null,
                retailerCurrencyCode = null,
                brandOwnerToken = null,
                originAddressToken = null,
                destinationAddressToken = null,
            ),
            existingShipmentTokensByTrackingNumber = existingShipmentTokensByTrackingNumber,
        ),
    )

    private fun csvWith(vararg dataRows: String): String =
        (listOf("Lead Tracking Number,Child Tracking Number") + dataRows).joinToString("\n")
}
