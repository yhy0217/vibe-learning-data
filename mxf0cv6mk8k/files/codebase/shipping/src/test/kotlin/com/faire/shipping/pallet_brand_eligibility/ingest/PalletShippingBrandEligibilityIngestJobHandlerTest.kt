package com.faire.shipping.pallet_brand_eligibility.ingest

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK
import com.faire.shipments.CoreShipmentSetting.PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH
import com.faire.shipping.pallet_shipping.service.brand_eligibility.PalletShippingBrandEligibilityData
import com.faire.shipping.pallet_shipping.service.brand_eligibility.PalletShippingBrandEligibilityIngestService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityIngestJobHandlerTest {
    private val ingestService = mockk<PalletShippingBrandEligibilityIngestService>()
    private val env = mockk<Env> {
        every { infrastructureName } returns "production"
    }
    private val settings = mockk<Settings>()

    private val handler = PalletShippingBrandEligibilityIngestJobHandler(
        ingestService = ingestService,
        env = env,
        settings = settings,
    )

    private val bucketName = "faire-us-east-1-production-datascience"
    private val job = PalletShippingBrandEligibilityIngestJob()

    @BeforeEach
    fun setUp() {
        every { settings.get(ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK) } returns true
        every { settings.get(PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH) } returns "eligibility.csv"
    }

    @Test
    fun `skips without reading the file when ingestion is disabled`() {
        every { settings.get(ENABLE_PALLET_SHIPPING_BRAND_ELIGIBILITY_TASK) } returns false

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Pallet brand eligibility ingestion is disabled"))
        verify(exactly = 0) { ingestService.readEligibilityData(any(), any()) }
        verify(exactly = 0) { ingestService.upsertDagEligibility(any()) }
    }

    @Test
    fun `skips without reading the file when the S3 file path is not configured`() {
        every { settings.get(PALLET_SHIPPING_BRAND_ELIGIBILITY_S3_FILE_PATH) } returns ""

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Pallet brand eligibility S3 file path is not configured"))
        verify(exactly = 0) { ingestService.readEligibilityData(any(), any()) }
        verify(exactly = 0) { ingestService.upsertDagEligibility(any()) }
    }

    @Test
    fun `retries when the eligibility file cannot be read`() {
        every { ingestService.readEligibilityData(bucketName, "eligibility.csv") } returns null

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.retry("Unable to read eligibility file $bucketName/eligibility.csv"))
        verify(exactly = 0) { ingestService.upsertDagEligibility(any()) }
    }

    @Test
    fun `applies brand rows in chunks of 100 and completes`() {
        val rows = (1..201).map { index ->
            PalletShippingBrandEligibilityData(
                brandToken = Token.generate<BRAND>(),
                eligibleForPalletShipping = index % 2 == 0,
            )
        }
        val appliedChunks = mutableListOf<List<PalletShippingBrandEligibilityData>>()
        every { ingestService.readEligibilityData(bucketName, "eligibility.csv") } returns rows
        every { ingestService.upsertDagEligibility(any()) } answers {
            appliedChunks.add(firstArg())
            1
        }

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(appliedChunks.map { it.size }).containsExactly(100, 100, 1)
        assertThat(appliedChunks.flatten()).isEqualTo(rows)
    }

    @Test
    fun `drops rows whose token is not a brand token`() {
        val brandRow = PalletShippingBrandEligibilityData(
            brandToken = Token.generate<BRAND>(),
            eligibleForPalletShipping = true,
        )
        val nonBrandRow = PalletShippingBrandEligibilityData(
            brandToken = "r_retailer".toToken<BRAND>(),
            eligibleForPalletShipping = true,
        )
        every { ingestService.readEligibilityData(bucketName, "eligibility.csv") } returns listOf(
            nonBrandRow,
            brandRow,
        )
        every { ingestService.upsertDagEligibility(listOf(brandRow)) } returns 1

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        verify(exactly = 1) { ingestService.upsertDagEligibility(listOf(brandRow)) }
    }

    @Test
    fun `keeps applying later chunks and retries when a chunk fails`() {
        val rows = (1..101).map { index ->
            PalletShippingBrandEligibilityData(
                brandToken = Token.generate<BRAND>(),
                eligibleForPalletShipping = true,
            )
        }
        every { ingestService.readEligibilityData(bucketName, "eligibility.csv") } returns rows
        every { ingestService.upsertDagEligibility(rows.take(100)) } throws IllegalStateException("db down")
        every { ingestService.upsertDagEligibility(rows.takeLast(1)) } returns 1

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.retry("1 pallet brand eligibility chunks failed"))
        verify(exactly = 1) { ingestService.upsertDagEligibility(rows.takeLast(1)) }
    }

    @Test
    fun `applies nothing for a file with no rows`() {
        every { ingestService.readEligibilityData(bucketName, "eligibility.csv") } returns listOf()

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        verify(exactly = 0) { ingestService.upsertDagEligibility(any()) }
    }
}
