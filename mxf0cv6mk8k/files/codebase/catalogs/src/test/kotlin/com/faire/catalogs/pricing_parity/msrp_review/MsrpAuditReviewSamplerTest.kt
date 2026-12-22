package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditReviewSampler
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditReviewBypassConfig
import com.faire.proto.pricing_parity.msrp_review.MsrpInitialReviewFixedBypassPolicy
import com.faire.proto.pricing_parity.msrp_review.MsrpQaReviewFixedBypassPolicy
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditReviewSamplerTest {
    private val settings = mockk<Settings>()
    private val randoms = mockk<Randoms>()
    private val session = mockk<ReadSession>()
    private val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()

    private val sampler = MsrpAuditReviewSampler(settings = settings, randoms = randoms)

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewItemQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewItemQueries)
    }

    @Test
    fun `sampleQaReviews samples fixed-size subset from initial-review-required items`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(qaSampleSize = 2)
        val requiredItemTokens = List(5) { Token.generate<MSRP_REVIEW_ITEM>() }
        every {
            MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken, selectRequiredReviewsOnly = true)
        } returns requiredItemTokens
        every { randoms.nextInt(5) } returns 0
        every { randoms.nextInt(4) } returns 0

        val result = sampler.sampleQaReviews(session, auditToken)

        assertThat(result).hasSize(2)
        assertThat(result).doesNotHaveDuplicates()
        assertThat(requiredItemTokens).containsAll(result)
    }

    @Test
    fun `sampleQaReviews returns all required items when count is less than sample size`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(qaSampleSize = 10)
        val requiredItemTokens = List(3) { Token.generate<MSRP_REVIEW_ITEM>() }
        every {
            MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken, selectRequiredReviewsOnly = true)
        } returns requiredItemTokens

        val result = sampler.sampleQaReviews(session, auditToken)

        assertThat(result).containsExactlyElementsOf(requiredItemTokens)
    }

    @Test
    fun `sampleQaReviews returns all required items when count equals sample size`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(qaSampleSize = 3)
        val requiredItemTokens = List(3) { Token.generate<MSRP_REVIEW_ITEM>() }
        every {
            MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken, selectRequiredReviewsOnly = true)
        } returns requiredItemTokens

        val result = sampler.sampleQaReviews(session, auditToken)

        assertThat(result).containsExactlyElementsOf(requiredItemTokens)
    }

    @Test
    fun `sampleQaReviews returns empty when no initial-review-required items exist`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(qaSampleSize = 5)
        every {
            MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken, selectRequiredReviewsOnly = true)
        } returns listOf()

        val result = sampler.sampleQaReviews(session, auditToken)

        assertThat(result).isEmpty()
    }

    @Test
    fun `sampleQaReviews throws when qaReviewFixedPolicy is null`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns MsrpAuditReviewBypassConfig(
            qaReviewFixedPolicy = null,
        )

        assertThatThrownBy { sampler.sampleQaReviews(session, auditToken) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Configured audit bypass QA review sample size must be non zero")
    }

    @Test
    fun `sampleQaReviews throws when manualReviewSampleSize is zero`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(qaSampleSize = 0)

        assertThatThrownBy { sampler.sampleQaReviews(session, auditToken) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Configured audit bypass QA review sample size must be non zero")
    }

    @Test
    fun `sampleInitialReviews returns all items when item count is less than sample size`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(initialSampleSize = 10)
        val itemTokens = List(3) { Token.generate<MSRP_REVIEW_ITEM>() }
        every { MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken) } returns itemTokens

        val result = sampler.sampleInitialReviews(session, auditToken)

        assertThat(result).hasSize(3)
    }

    @Test
    fun `sampleInitialReviews returns all items when item count equals sample size`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(initialSampleSize = 3)
        val itemTokens = List(3) { Token.generate<MSRP_REVIEW_ITEM>() }
        every { MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken) } returns itemTokens

        val result = sampler.sampleInitialReviews(session, auditToken)

        assertThat(result).hasSize(3)
    }

    @Test
    fun `sampleInitialReviews returns fixed-size subset using nextInt values when item count exceeds sample size`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(initialSampleSize = 2)
        val itemTokens = List(5) { Token.generate<MSRP_REVIEW_ITEM>() }
        every { MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken) } returns itemTokens
        every { randoms.nextInt(5) } returns 0
        every { randoms.nextInt(4) } returns 0

        val result = sampler.sampleInitialReviews(session, auditToken)

        assertThat(result).hasSize(2)
        assertThat(result).doesNotHaveDuplicates()
    }

    @Test
    fun `sampleInitialReviews throws when initialReviewFixedPolicy is null`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns MsrpAuditReviewBypassConfig(
            initialReviewFixedPolicy = null,
        )

        assertThatThrownBy { sampler.sampleInitialReviews(session, auditToken) }
            .isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `sampleInitialReviews throws when manualReviewSampleSize is zero`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(initialSampleSize = 0)

        assertThatThrownBy { sampler.sampleInitialReviews(session, auditToken) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `sampleInitialReviews throws when manualReviewSampleSize is negative`() {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns bypassConfig(initialSampleSize = -1)

        assertThatThrownBy { sampler.sampleInitialReviews(session, auditToken) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun bypassConfig(
        initialSampleSize: Int = 18,
        qaSampleSize: Int = 5,
    ): MsrpAuditReviewBypassConfig = MsrpAuditReviewBypassConfig(
        initialReviewFixedPolicy = MsrpInitialReviewFixedBypassPolicy(
            manualReviewSampleSize = initialSampleSize,
        ),
        qaReviewFixedPolicy = MsrpQaReviewFixedBypassPolicy(
            manualReviewSampleSize = qaSampleSize,
        ),
    )
}
