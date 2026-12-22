package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.OUTREACH
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrandsFetcher
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementOutreachEligibilityTask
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
internal class MsrpEnforcementOutreachEligibilityTaskTest {

    private val brandsFetcher = mockk<MsrpEnforcementOutreachBrandsFetcher>()
    private val jobPublisher = mockk<JobPublisher>()

    private val publishedBatches = mutableListOf<List<SendMsrpEnforcementEmailJob>>()

    private val task = MsrpEnforcementOutreachEligibilityTask(
        brandsFetcher = brandsFetcher,
        jobPublisher = jobPublisher,
    )

    init {
        every { jobPublisher.publishInBatch(capture(publishedBatches)) } returns Unit
    }

    @Test
    fun `publishes one outreach job per eligible brand`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        every { brandsFetcher.loadBrandTokens() } returns setOf(brandA, brandB)

        task.doWork()

        assertThat(publishedBatches).hasSize(1)
        assertThat(publishedBatches.single()).containsExactlyInAnyOrder(
            SendMsrpEnforcementEmailJob(brandToken = brandA, emailType = OUTREACH),
            SendMsrpEnforcementEmailJob(brandToken = brandB, emailType = OUTREACH),
        )
    }

    @Test
    fun `publishes nothing when no brands are eligible`() {
        every { brandsFetcher.loadBrandTokens() } returns setOf()

        task.doWork()

        assertThat(publishedBatches).isEmpty()
    }
}
