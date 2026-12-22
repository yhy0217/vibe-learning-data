package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.PRODUCTS_DOWNRANKED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedBrandsFetcher
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementProductsDownrankedEligibilityTask
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementProductsDownrankedEligibilityTaskTest {

    private val brandsFetcher = mockk<MsrpEnforcementProductsDownrankedBrandsFetcher>()
    private val jobPublisher = mockk<JobPublisher>()

    private val publishedBatches = mutableListOf<List<SendMsrpEnforcementEmailJob>>()

    private val task = MsrpEnforcementProductsDownrankedEligibilityTask(
        brandsFetcher = brandsFetcher,
        jobPublisher = jobPublisher,
    )

    init {
        every { jobPublisher.publishInBatch(capture(publishedBatches)) } returns Unit
    }

    @Test
    fun `publishes one products-downranked job per eligible brand`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        every { brandsFetcher.loadBrandTokens() } returns setOf(brandA, brandB)

        task.doWork()

        assertThat(publishedBatches).hasSize(1)
        assertThat(publishedBatches.single()).containsExactlyInAnyOrder(
            SendMsrpEnforcementEmailJob(brandToken = brandA, emailType = PRODUCTS_DOWNRANKED),
            SendMsrpEnforcementEmailJob(brandToken = brandB, emailType = PRODUCTS_DOWNRANKED),
        )
    }

    @Test
    fun `publishes nothing when no brands are eligible`() {
        every { brandsFetcher.loadBrandTokens() } returns setOf()

        task.doWork()

        assertThat(publishedBatches).isEmpty()
    }
}
