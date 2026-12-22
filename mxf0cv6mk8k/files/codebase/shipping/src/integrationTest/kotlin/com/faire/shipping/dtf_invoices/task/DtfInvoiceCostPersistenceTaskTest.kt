package com.faire.shipping.dtf_invoices.task

import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Bucket
import com.faire.core.vendor.amazon.s3.TypeSafeBucketS3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.dtf_invoices.jobs.DtfInvoiceFeedIngestionJob
import com.faire.shipping.dtf_invoices.persistence.queries.DtfInvoiceTrackingCodeCostQueries
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BUCKET_NAME = "shipping-carrier-dtf-invoices"
private const val FEDEX_FIXTURE = "dtf_invoices/fedex_us_ca_invoices.csv"

@MiskTest(startService = true)
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceCostPersistenceTaskTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var typeSafeBucketS3Client: TypeSafeBucketS3Client

    @Inject
    private lateinit var s3BucketFactory: S3Bucket.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    @CrdbReadWrite
    private lateinit var costTransactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `ingestion task stores a cost for the charge whose tracking code matches a FedEx shipment`() {
        val shipmentToken = seedFedExShipment(trackingCode = "875384370473")
        val bucket = s3BucketFactory.forName(BUCKET_NAME)
        typeSafeBucketS3Client.put(bucket, "${FEDEX_US_CA.s3Prefix}fedex.csv", ResourceReader.read(FEDEX_FIXTURE))

        taskRunner.runTask<DtfInvoiceIngestionTask>()
        jobPublisher.processJobsOfType<DtfInvoiceFeedIngestionJob>()

        val stored = costTransactor.callPrimaryReadOnly { session ->
            DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens(session, listOf(shipmentToken))
        }
        assertThat(stored.keys).containsExactly(shipmentToken)
        with(stored.getValue(shipmentToken)) {
            assertThat(netChargeAmountMinor).isEqualTo(7051L)
            assertThat(trackingCode).isEqualTo("875384370473")
            assertThat(carrier).isEqualTo(ShipmentCarrier.FEDEX)
            assertThat(carrierInvoiceId).isEqualTo("260276142")
        }
    }

    private fun seedFedExShipment(trackingCode: String): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session = session,
                trackingCode = trackingCode,
                provider = ShipmentCarrier.FEDEX,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            ).token
        }
    }
}
