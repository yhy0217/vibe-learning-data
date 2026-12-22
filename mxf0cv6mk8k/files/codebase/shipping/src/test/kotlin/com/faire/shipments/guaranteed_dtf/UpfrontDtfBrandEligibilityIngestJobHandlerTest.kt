package com.faire.shipments.guaranteed_dtf

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK
import com.faire.shipments.CoreShipmentSetting.GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH
import com.faire.shipping.guaranteed_dtf.jobs.UpfrontDtfBrandEligibilityIngestJob
import com.faire.shipping.guaranteed_dtf.service.GuaranteedDtfBrandEligibilityData
import com.faire.shipping.guaranteed_dtf.service.GuaranteedDtfBrandEligibilityService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class UpfrontDtfBrandEligibilityIngestJobHandlerTest {
    private val eligibilityService = mockk<GuaranteedDtfBrandEligibilityService>()
    private val env = mockk<Env> {
        every { infrastructureName } returns "production"
    }
    private val settings = mockk<Settings>()
    private val invariantFactory = mockk<Invariant.Factory> {
        every { create(any<Logger>()) } returns Invariant.createStandalone(Logger.getLogger(ProductArea.DUTIES))
    }

    private val handler = UpfrontDtfBrandEligibilityIngestJobHandler(
        eligibilityService = eligibilityService,
        env = env,
        settings = settings,
        invariantFactory = invariantFactory,
    )

    private val bucketName = "faire-us-east-1-production-datascience"
    private val job = UpfrontDtfBrandEligibilityIngestJob()

    @BeforeEach
    fun setUp() {
        every { settings.get(ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK) } returns true
        every { settings.get(GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH) } returns "eligibility.csv"
    }

    @Test
    fun `skips without reading the file when ingestion is disabled`() {
        every { settings.get(ENABLE_GUARANTEED_DTF_BRAND_ELIGIBILITY_TASK) } returns false

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Upfront DTF brand eligibility ingestion is disabled"))
        verify(exactly = 0) { eligibilityService.readEligibilityData(any(), any()) }
        verify(exactly = 0) { eligibilityService.updateBrandEligibility(any()) }
    }

    @Test
    fun `skips without reading the file when the S3 file path is not configured`() {
        every { settings.get(GUARANTEED_DTF_BRAND_ELIGIBILITY_S3_FILE_PATH) } returns ""

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.skip("Upfront DTF brand eligibility S3 file path is not configured"))
        verify(exactly = 0) { eligibilityService.readEligibilityData(any(), any()) }
        verify(exactly = 0) { eligibilityService.updateBrandEligibility(any()) }
    }

    @Test
    fun `retries when the eligibility file cannot be read`() {
        every { eligibilityService.readEligibilityData(bucketName, "eligibility.csv") } returns null

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.retry("Unable to read eligibility file $bucketName/eligibility.csv"))
        verify(exactly = 0) { eligibilityService.updateBrandEligibility(any()) }
    }

    @Test
    fun `applies brand rows in chunks of 100 and completes`() {
        val rows = (1..201).map { index ->
            GuaranteedDtfBrandEligibilityData(
                brandToken = "b_brand$index".toToken<BRAND>(),
                eligibleForUpfrontDtf = index % 2 == 0,
            )
        }
        val appliedChunks = mutableListOf<List<GuaranteedDtfBrandEligibilityData>>()
        every { eligibilityService.readEligibilityData(bucketName, "eligibility.csv") } returns rows
        every { eligibilityService.updateBrandEligibility(any()) } answers {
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
        val brandRow = GuaranteedDtfBrandEligibilityData(
            brandToken = "b_valid".toToken<BRAND>(),
            eligibleForUpfrontDtf = true,
        )
        val nonBrandRow = GuaranteedDtfBrandEligibilityData(
            brandToken = "r_retailer".toToken<BRAND>(),
            eligibleForUpfrontDtf = true,
        )
        every { eligibilityService.readEligibilityData(bucketName, "eligibility.csv") } returns listOf(
            nonBrandRow,
            brandRow,
        )
        every { eligibilityService.updateBrandEligibility(listOf(brandRow)) } returns 1

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        verify(exactly = 1) { eligibilityService.updateBrandEligibility(listOf(brandRow)) }
    }

    @Test
    fun `keeps applying later chunks and retries when a chunk fails`() {
        val rows = (1..101).map { index ->
            GuaranteedDtfBrandEligibilityData(
                brandToken = "b_brand$index".toToken<BRAND>(),
                eligibleForUpfrontDtf = true,
            )
        }
        every { eligibilityService.readEligibilityData(bucketName, "eligibility.csv") } returns rows
        every { eligibilityService.updateBrandEligibility(rows.take(100)) } throws IllegalStateException("db down")
        every { eligibilityService.updateBrandEligibility(rows.takeLast(1)) } returns 1

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.retry("1 upfront DTF eligibility chunks failed"))
        verify(exactly = 1) { eligibilityService.updateBrandEligibility(rows.takeLast(1)) }
    }

    @Test
    fun `applies nothing for a file with no rows`() {
        every { eligibilityService.readEligibilityData(bucketName, "eligibility.csv") } returns listOf()

        val result = handler.handle(job)

        assertThat(result).isEqualTo(JobRun.done())
        verify(exactly = 0) { eligibilityService.updateBrandEligibility(any()) }
    }
}
