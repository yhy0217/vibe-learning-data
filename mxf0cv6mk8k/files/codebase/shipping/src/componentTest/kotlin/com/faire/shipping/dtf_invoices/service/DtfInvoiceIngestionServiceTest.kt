package com.faire.shipping.dtf_invoices.service

import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Bucket
import com.faire.core.vendor.amazon.s3.TypeSafeBucketS3Client
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Shipment
import com.faire.proto.shipping.DtfInvoiceChargeBreakdownModeEnum.DtfInvoiceChargeBreakdownMode
import com.faire.shipments.DtfInvoiceCostBreakdownTotals
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostPublishingTestModule
import com.faire.shipping.dtf_invoices.persistence.entities.ShippingDtfInvoiceCostEntitiesModule
import com.faire.shipping.dtf_invoices.persistence.queries.DtfInvoiceTrackingCodeCostQueries
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.shipping.dtf_invoices.service.DtfInvoiceObjectResult.Parsed
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private const val BUCKET_NAME = "shipping-carrier-dtf-invoices"
private const val DHL_FIXTURE = "dtf_invoices/dhl_duty_invoice.csv"
private const val FEDEX_FIXTURE = "dtf_invoices/fedex_us_ca_invoices.csv"
private const val UPS_FIXTURE = "dtf_invoices/ups_invoice_2212953918.csv"
private const val MATCHED_FEDEX_TRACKING_CODE = "875384370473"

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceIngestionServiceTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbEasyPostShipment::class,
            ),
            ShippingDtfInvoiceCostEntitiesModule,
            DtfInvoiceCostPublishingTestModule,
            ShippingCrdbSchemaSuppressionsModule,
            CrdbDefaultCustomAliasTestModule,
        )
        .build()

    @Inject
    private lateinit var ingestionService: DtfInvoiceIngestionService

    @Inject
    private lateinit var typeSafeBucketS3Client: TypeSafeBucketS3Client

    @Inject
    private lateinit var s3BucketFactory: S3Bucket.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    private val bucket by lazy { s3BucketFactory.forName(BUCKET_NAME) }
    private val dhlCsv = ResourceReader.read(DHL_FIXTURE)
    private val fedexCsv = ResourceReader.read(FEDEX_FIXTURE)
    private val upsCsv = ResourceReader.read(UPS_FIXTURE)

    @Test
    fun `breaking UPS charges down changes only each parsed charge's breakdown`() {
        putCsv(UPS_EDI, "ups.csv", upsCsv)

        val off = ingest(UPS_EDI, persistCosts = false).filterIsInstance<Parsed>().single()
        val parse = ingest(UPS_EDI, persistCosts = false, chargeBreakdownMode = DtfInvoiceChargeBreakdownMode.PARSE)
            .filterIsInstance<Parsed>()
            .single()

        assertThat(off.parse.charges.map { it.breakdown }).containsOnly(DtfInvoiceChargeBreakdown.NotComputed)
        assertThat(parse.parse.charges.map { it.breakdown })
            .hasOnlyElementsOfType(DtfInvoiceChargeBreakdown.Complete::class.java)
        assertThat(parse.parse.copy(charges = parse.parse.charges.map { it.copy(breakdown = DtfInvoiceChargeBreakdown.NotComputed) }))
            .isEqualTo(off.parse)
    }

    @Test
    fun `persists nothing and counts every charge unresolved when no shipment matches`() {
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        val fedex = ingest(FEDEX_US_CA)
            .filterIsInstance<Parsed>()
            .single()

        assertThat(fedex.write).isEqualTo(
            DtfInvoiceCostWrite.Completed(
                inserted = 0,
                skippedDuplicateCharge = 0,
                skippedAlreadyCosted = 0,
                skippedIncompleteBreakdown = 0,
                chargesNoMatchingShipment = 5,
                chargesMatchedUnexpectedCarrier = 0,
                chargesMatchedMultipleShipments = 0,
                chargesMatchedNonSwf = 0,
            ),
        )
    }

    @Test
    fun `PARSE breakdown mode stores a matched charge's cost without its totals`() {
        val shipmentToken = seedFedExShipment(MATCHED_FEDEX_TRACKING_CODE)
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        val fedex = ingest(FEDEX_US_CA, chargeBreakdownMode = DtfInvoiceChargeBreakdownMode.PARSE)
            .filterIsInstance<Parsed>()
            .single()

        assertThat(fedex.parse.charges.single { it.trackingCode == MATCHED_FEDEX_TRACKING_CODE }.breakdown)
            .isInstanceOf(DtfInvoiceChargeBreakdown.Complete::class.java)
        assertThat(storedBreakdownTotals(shipmentToken)).isNull()
    }

    @Test
    fun `STORE breakdown mode stores a matched charge's totals with its cost`() {
        val shipmentToken = seedFedExShipment(MATCHED_FEDEX_TRACKING_CODE)
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        ingest(FEDEX_US_CA, chargeBreakdownMode = DtfInvoiceChargeBreakdownMode.STORE)

        assertThat(storedBreakdownTotals(shipmentToken)).isEqualTo(
            DtfInvoiceCostBreakdownTotals(
                dutiesAmountMinor = 1234L,
                taxesAmountMinor = 4567L,
                feesAmountMinor = 1250L,
                disbursementFeesAmountMinor = 1250L,
            ),
        )
    }

    @Test
    fun `parses but neither resolves nor stores when costs are not persisted, however old the object`() {
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)
        clock.advance(Duration.ofHours(25))

        val fedex = ingestFedexParsed(persistCosts = false)

        assertThat(fedex.parse.charges).hasSize(5)
        assertThat(fedex.write).isEqualTo(DtfInvoiceCostWrite.PersistenceDisabled)
        assertThat(fedex.moveOutcome)
            .isEqualTo(DtfInvoiceMoveOutcome.Retained(DtfInvoiceRetainedReason.PERSISTENCE_DISABLED))
        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.s3Prefix}fedex.csv")
    }

    @Test
    fun `moves a persisted object with nothing left to resolve so the next run does not read it again`() {
        putCsv(FEDEX_US_CA, "header-only.csv", fedexCsv.lines().first() + "\n")

        val fedex = ingestFedexParsed()

        assertThat(fedex.moveOutcome).isEqualTo(DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.PROCESSED))
        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.processedPrefix}header-only.csv")
        assertThat(ingest(FEDEX_US_CA)).isEmpty()
    }

    @Test
    fun `leaves a persisted object with unresolved charges in place so a later run retries the lookup`() {
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        val fedex = ingestFedexParsed()

        assertThat((fedex.write as DtfInvoiceCostWrite.Completed).chargesUnresolved).isGreaterThan(0)
        assertThat(fedex.moveOutcome)
            .isEqualTo(DtfInvoiceMoveOutcome.Retained(DtfInvoiceRetainedReason.UNRESOLVED_CHARGES))
        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.s3Prefix}fedex.csv")
    }

    @Test
    fun `moves an object with unresolved charges under failed once it is older than the retry window`() {
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)
        clock.advance(Duration.ofHours(25))

        val fedex = ingest(FEDEX_US_CA)
            .filterIsInstance<Parsed>()
            .single()

        assertThat((fedex.write as DtfInvoiceCostWrite.Completed).chargesUnresolved).isGreaterThan(0)
        assertThat(fedex.moveOutcome).isEqualTo(DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.FAILED))
        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.failedPrefix}fedex.csv")
        assertThat(ingest(FEDEX_US_CA)).isEmpty()
    }

    @Test
    fun `hands each object over before ingesting the next`() {
        val header = fedexCsv.lines().first() + "\n"
        putCsv(FEDEX_US_CA, "a.csv", header)
        putCsv(FEDEX_US_CA, "b.csv", header)
        val keysWhenHandedOver = mutableListOf<List<String>>()

        ingestionService.ingestFeed(FEDEX_US_CA, persistCosts = true, chargeBreakdownMode = DtfInvoiceChargeBreakdownMode.OFF) {
            keysWhenHandedOver += listedKeys(FEDEX_US_CA)
        }

        assertThat(keysWhenHandedOver.first())
            .containsExactlyInAnyOrder("${FEDEX_US_CA.processedPrefix}a.csv", "${FEDEX_US_CA.s3Prefix}b.csv")
    }

    @Test
    fun `leaves an object with an unrecognized layout in place to be retried`() {
        putCsv(FEDEX_US_CA, "renamed-columns.csv", "\"a\",\"b\",\"c\"\n")

        val fedex = ingest(FEDEX_US_CA)

        assertThat(fedex.single()).isInstanceOf(DtfInvoiceObjectResult.UnrecognizedLayout::class.java)
        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.s3Prefix}renamed-columns.csv")
    }

    @Test
    fun `each feed ingests only the objects under its own prefix`() {
        putCsv(DHL_DUTY_INVOICES, "dhl.csv", dhlCsv)
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        val dhl = ingest(DHL_DUTY_INVOICES).filterIsInstance<Parsed>().single()
        assertThat(dhl.parse.charges.map { it.carrierInvoiceId }).containsExactly("BRSIR04406480")

        val fedex = ingest(FEDEX_US_CA).filterIsInstance<Parsed>().single()
        assertThat(fedex.parse.charges.map { it.carrierInvoiceId }).containsExactly(
            "260276142",
            "260400001",
            "260400001",
            "260581750",
            "926901761",
        )
    }

    @Test
    fun `matches a punctuated tracking code directly on CockroachDB`() {
        val shipmentToken = seedFedExShipment("8753-8437 0473")
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        val fedex = ingestFedexParsed()

        assertThat((fedex.write as DtfInvoiceCostWrite.Completed).inserted).isEqualTo(1)
        val stored = transactor.callPrimaryReadOnly { session ->
            DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens(session, listOf(shipmentToken))
        }
        assertThat(stored).containsKey(shipmentToken)
    }

    private fun putCsv(feed: DtfInvoiceFeed, fileName: String, content: String) {
        typeSafeBucketS3Client.put(bucket, "${feed.s3Prefix}$fileName", content)
    }

    private fun ingestFedexParsed(persistCosts: Boolean = true): Parsed =
        ingest(FEDEX_US_CA, persistCosts).filterIsInstance<Parsed>().single()

    private fun ingest(
        feed: DtfInvoiceFeed,
        persistCosts: Boolean = true,
        chargeBreakdownMode: DtfInvoiceChargeBreakdownMode = DtfInvoiceChargeBreakdownMode.OFF,
    ): List<DtfInvoiceObjectResult> = buildList {
        ingestionService.ingestFeed(feed, persistCosts, chargeBreakdownMode) { add(it) }
    }

    private fun listedKeys(feed: DtfInvoiceFeed): List<String> =
        typeSafeBucketS3Client.listObjects(bucket, feed.s3Prefix).map { it.key }

    private fun seedFedExShipment(trackingCode: String): Token<SHIPMENT> = transactor.callPrimary { session ->
        dbShipmentFactory.create(
            session = session,
            trackingCode = trackingCode,
            provider = ShipmentCarrier.FEDEX,
            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
            trackingCodeUpdatedAt = clock.currentDateTime(),
        ).token
    }

    private fun storedBreakdownTotals(shipmentToken: Token<SHIPMENT>): DtfInvoiceCostBreakdownTotals? {
        val stored = transactor.callPrimaryReadOnly { session ->
            DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens(session, listOf(shipmentToken))
        }
        return stored.getValue(shipmentToken).breakdownTotals
    }
}
