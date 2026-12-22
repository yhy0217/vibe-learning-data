package com.faire.shipping.dtf_invoices.service

import com.faire.api.isIllegalStateException
import com.faire.common.ResourceReader
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.S3Bucket
import com.faire.core.vendor.amazon.s3.S3ObjectMetadata
import com.faire.core.vendor.amazon.s3.TypeSafeBucketS3Client
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFetchResult.Failure
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFetchResult.Fetched
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination.FAILED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination.PROCESSED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceObjectListing.Listed
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BUCKET_NAME = "shipping-carrier-dtf-invoices"
private const val DHL_FIXTURE = "dtf_invoices/dhl_duty_invoice.csv"
private const val FEDEX_FIXTURE = "dtf_invoices/fedex_us_ca_invoices.csv"

@MiskTest(startService = false)
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceCsvFetcherTest {
    @MiskTestModule
    private val module = DtfInvoiceIngestionComponentTestModule

    @Inject
    private lateinit var fetcher: DtfInvoiceCsvFetcher

    @Inject
    private lateinit var typeSafeBucketS3Client: TypeSafeBucketS3Client

    @Inject
    private lateinit var s3BucketFactory: S3Bucket.Factory

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    private val bucket by lazy { s3BucketFactory.forName(BUCKET_NAME) }
    private val dhlCsv = ResourceReader.read(DHL_FIXTURE)
    private val fedexCsv = ResourceReader.read(FEDEX_FIXTURE)

    @Test
    fun `does not attribute objects to the wrong feed`() {
        putCsv(DHL_DUTY_INVOICES, "dhl.csv", dhlCsv)
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)

        assertThat(listedKeys(DHL_DUTY_INVOICES)).containsExactly("${DHL_DUTY_INVOICES.s3Prefix}dhl.csv")
        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.s3Prefix}fedex.csv")
    }

    @Test
    fun `empty prefix returns no results and does not throw`() {
        for (feed in DtfInvoiceFeed.entries) {
            assertThat((fetcher.listObjects(feed) as Listed).objects).isEmpty()
        }
    }

    @Test
    fun `records Failure for an unreadable object and continues with the rest`() {
        putCsv(FEDEX_US_CA, "bad.csv", fedexCsv)
        putCsv(FEDEX_US_CA, "good.csv", fedexCsv)
        amazonS3.throwOnGetObject(bucket.name, "${FEDEX_US_CA.s3Prefix}bad.csv")

        val results = listed(FEDEX_US_CA).map { metadata -> fetcher.fetchRows(FEDEX_US_CA, metadata) }

        val failure = results.filterIsInstance<Failure>().single()
        with(failure) {
            assertThat(key).isEqualTo("${FEDEX_US_CA.s3Prefix}bad.csv")
            assertThat(cause).isIllegalStateException()
        }
        val fetched = results.filterIsInstance<Fetched>().single()
        with(fetched) {
            assertThat(key).isEqualTo("${FEDEX_US_CA.s3Prefix}good.csv")
            assertThat(rows).isNotEmpty()
        }
    }

    @Test
    fun `parses a quoted field containing a comma and a newline`() {
        val csv = fedexCsv.replace(
            "\"FedEx Intl Connect Plus\"",
            "\"FedEx Intl Connect Plus,\nextra\"",
        )
        putCsv(FEDEX_US_CA, "quoted.csv", csv)

        val fetched = fetcher.fetchRows(FEDEX_US_CA, listed(FEDEX_US_CA).single()) as Fetched

        assertThat(fetched.rows.flatMap { it.cells }).anyMatch { cell ->
            cell.contains("FedEx Intl Connect Plus,") && cell.contains("extra")
        }
    }

    @Test
    fun `skips prefix placeholders and zero-byte objects`() {
        typeSafeBucketS3Client.put(bucket, FEDEX_US_CA.s3Prefix, "")
        typeSafeBucketS3Client.put(bucket, "${FEDEX_US_CA.s3Prefix}empty.csv", "")
        putCsv(FEDEX_US_CA, "real.csv", fedexCsv)

        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.s3Prefix}real.csv")
    }

    @Test
    fun `skips objects already moved under the processed or failed prefix`() {
        typeSafeBucketS3Client.put(bucket, "${FEDEX_US_CA.processedPrefix}done.csv", fedexCsv)
        typeSafeBucketS3Client.put(bucket, "${FEDEX_US_CA.failedPrefix}gave-up.csv", fedexCsv)
        putCsv(FEDEX_US_CA, "new.csv", fedexCsv)

        assertThat(listedKeys(FEDEX_US_CA)).containsExactly("${FEDEX_US_CA.s3Prefix}new.csv")
    }

    @Test
    fun `move copies the object under the destination prefix and deletes the original`() {
        putCsv(FEDEX_US_CA, "fedex.csv", fedexCsv)
        putCsv(FEDEX_US_CA, "unresolved.csv", fedexCsv)
        val processedKey = "${FEDEX_US_CA.processedPrefix}fedex.csv"
        val failedKey = "${FEDEX_US_CA.failedPrefix}unresolved.csv"

        val processed = fetcher.move(FEDEX_US_CA, "${FEDEX_US_CA.s3Prefix}fedex.csv", PROCESSED)
        val failed = fetcher.move(FEDEX_US_CA, "${FEDEX_US_CA.s3Prefix}unresolved.csv", FAILED)

        assertThat(listOf(processed, failed)).containsOnly(DtfInvoiceMoveResult.Moved)
        assertThat(typeSafeBucketS3Client.listObjects(bucket, FEDEX_US_CA.s3Prefix).map { it.key })
            .containsExactlyInAnyOrder(processedKey, failedKey)
        assertThat(typeSafeBucketS3Client.readFile(bucket, processedKey) { it.bufferedReader().readText() })
            .isEqualTo(fedexCsv)
    }

    @Test
    fun `move rejects a key outside the feed prefix or already moved without touching it`() {
        putCsv(DHL_DUTY_INVOICES, "dhl.csv", dhlCsv)
        val failedKey = "${FEDEX_US_CA.failedPrefix}gave-up.csv"
        typeSafeBucketS3Client.put(bucket, failedKey, fedexCsv)

        val outsidePrefix = fetcher.move(FEDEX_US_CA, "${DHL_DUTY_INVOICES.s3Prefix}dhl.csv", PROCESSED)
        val alreadyFailed = fetcher.move(FEDEX_US_CA, failedKey, PROCESSED)

        assertThat((outsidePrefix as DtfInvoiceMoveResult.Failed).cause).isIllegalStateException()
        assertThat((alreadyFailed as DtfInvoiceMoveResult.Failed).cause).isIllegalStateException()
        assertThat(listedKeys(DHL_DUTY_INVOICES)).containsExactly("${DHL_DUTY_INVOICES.s3Prefix}dhl.csv")
        assertThat(typeSafeBucketS3Client.listObjects(bucket, FEDEX_US_CA.s3Prefix).map { it.key })
            .containsExactly(failedKey)
    }

    @Test
    fun `a header-only object is fetched as rows`() {
        putCsv(FEDEX_US_CA, "header-only.csv", "Bill to Account Number\n")

        val fetched = fetcher.fetchRows(FEDEX_US_CA, listed(FEDEX_US_CA).single()) as Fetched

        assertThat(fetched.rows).hasSize(1)
    }

    private fun listed(feed: DtfInvoiceFeed): List<S3ObjectMetadata> = (fetcher.listObjects(feed) as Listed).objects

    private fun listedKeys(feed: DtfInvoiceFeed): List<String> = listed(feed).map { it.key }

    private fun putCsv(feed: DtfInvoiceFeed, fileName: String, content: String) {
        typeSafeBucketS3Client.put(bucket, "${feed.s3Prefix}$fileName", content)
    }
}
