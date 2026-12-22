package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditReviewSampler
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditSetupService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditSetupServiceTest {
    private val transactor = mockk<Transactor>()
    private val reviewSampler = mockk<MsrpAuditReviewSampler>()
    private val readSession = mockk<ReadSession>(relaxed = true)
    private val writeSession = mockk<WriteSession>(relaxed = true)

    private val service = MsrpAuditSetupService(
        transactor = transactor,
        reviewSampler = reviewSampler,
    )

    private val itemStubsByToken = mutableMapOf<Token<MSRP_REVIEW_ITEM>, DbMsrpReviewItem>()
    private val updatedItems = mutableListOf<DbMsrpReviewItem>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductUniverseProductOptionPriceQueries, MsrpReviewAuditQueries, MsrpReviewItemQueries)

        every { transactor.callPrimaryReadOnly(any(), any<KReadOnlySessionCall<Any>>()) } answers {
            secondArg<KReadOnlySessionCall<Any>>().invoke(readSession)
        }
        every { transactor.callPrimary(any(), any<KSessionCall<Any>>()) } answers {
            secondArg<KSessionCall<Any>>().invoke(writeSession)
        }

        every {
            ProductUniverseProductOptionPriceQueries
                .filterForBrandTokensWithUnqueuedReviewRequiredPrices(any(), any())
        } returns setOf()
        every { MsrpReviewAuditQueries.findByBrandTokensAndStates(any(), any(), any(), any()) } returns listOf()
        every { MsrpReviewItemQueries.countInitialReviewRequiredItemsByAuditToken(any(), any()) } returns mapOf()
        every { MsrpReviewItemQueries.findItemTokensByAudit(any(), any()) } returns listOf()
        every { MsrpReviewItemQueries.findByTokens(any(), any<Collection<Token<MSRP_REVIEW_ITEM>>>()) } answers {
            secondArg<Collection<Token<MSRP_REVIEW_ITEM>>>().map { itemStubsByToken.getValue(it) }
        }
        every { writeSession.update(any<DbMsrpReviewItem>()) } answers {
            val dbItem = firstArg<DbMsrpReviewItem>()
            updatedItems += dbItem
            dbItem
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductUniverseProductOptionPriceQueries, MsrpReviewAuditQueries, MsrpReviewItemQueries)
    }

    @Test
    fun `performInitialReviewSelectionMarking returns zero for empty brand list`() {
        val auditsSampled = service.performInitialReviewSelectionMarking(listOf())

        assertThat(auditsSampled).isEqualTo(0)
        assertThat(updatedItems).isEmpty()
    }

    @Test
    fun `performInitialReviewSelectionMarking samples and marks items for fully queued unpaused audit in initial review`() {
        val brand = Token.generate<BRAND>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val itemTokens = createReviewItemStubs(count = 3)
        stubEligibleAudits(setOf(brand), auditToken)
        every { reviewSampler.sampleInitialReviews(any(), auditToken) } returns itemTokens

        val auditsSampled = service.performInitialReviewSelectionMarking(listOf(brand))

        assertThat(auditsSampled).isEqualTo(1)
        assertThat(updatedItems.map { it.token }).containsExactlyInAnyOrderElementsOf(itemTokens)
        assertThat(updatedItems).allMatch { it.initialReviewRequired }
    }

    @Test
    fun `performInitialReviewSelectionMarking excludes brand with unqueued review required prices from sampling`() {
        val brand = Token.generate<BRAND>()
        every {
            ProductUniverseProductOptionPriceQueries
                .filterForBrandTokensWithUnqueuedReviewRequiredPrices(any(), setOf(brand))
        } returns setOf(brand)
        stubEligibleAudits(setOf(brand), Token.generate())

        val auditsSampled = service.performInitialReviewSelectionMarking(listOf(brand))

        assertThat(auditsSampled).isEqualTo(0)
        assertThat(updatedItems).isEmpty()
    }

    @Test
    fun `performInitialReviewSelectionMarking returns zero when no eligible audits returned`() {
        val brand = Token.generate<BRAND>()

        val auditsSampled = service.performInitialReviewSelectionMarking(listOf(brand))

        assertThat(auditsSampled).isEqualTo(0)
        assertThat(updatedItems).isEmpty()
    }

    @Test
    fun `performInitialReviewSelectionMarking marks every item instead of resampling an audit already having sampled items`() {
        val brand = Token.generate<BRAND>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val itemTokens = createReviewItemStubs(count = 3)
        stubEligibleAudits(setOf(brand), auditToken)
        every {
            MsrpReviewItemQueries.countInitialReviewRequiredItemsByAuditToken(any(), any())
        } returns mapOf(auditToken to 1L)
        every { MsrpReviewItemQueries.findItemTokensByAudit(any(), auditToken) } returns itemTokens

        val auditsSampled = service.performInitialReviewSelectionMarking(listOf(brand))

        assertThat(auditsSampled).isEqualTo(1)
        assertThat(updatedItems.map { it.token }).containsExactlyInAnyOrderElementsOf(itemTokens)
        assertThat(updatedItems).allMatch { it.initialReviewRequired }
    }

    @Test
    fun `performInitialReviewSelectionMarking does not count audit or mark items when sampler selects no items`() {
        val brand = Token.generate<BRAND>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        stubEligibleAudits(setOf(brand), auditToken)
        every { reviewSampler.sampleInitialReviews(any(), auditToken) } returns listOf()

        val auditsSampled = service.performInitialReviewSelectionMarking(listOf(brand))

        assertThat(auditsSampled).isEqualTo(0)
        assertThat(updatedItems).isEmpty()
    }

    @Test
    fun `performInitialReviewSelectionMarking counts each of multiple fully queued audits and marks their items`() {
        val firstBrand = Token.generate<BRAND>()
        val secondBrand = Token.generate<BRAND>()
        val firstAuditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val secondAuditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val firstItemTokens = createReviewItemStubs(count = 2)
        val secondItemTokens = createReviewItemStubs(count = 2)
        stubEligibleAudits(setOf(firstBrand, secondBrand), firstAuditToken, secondAuditToken)
        every { reviewSampler.sampleInitialReviews(any(), firstAuditToken) } returns firstItemTokens
        every { reviewSampler.sampleInitialReviews(any(), secondAuditToken) } returns secondItemTokens

        val auditsSampled = service.performInitialReviewSelectionMarking(listOf(firstBrand, secondBrand))

        assertThat(auditsSampled).isEqualTo(2)
        assertThat(updatedItems.map { it.token })
            .containsExactlyInAnyOrderElementsOf(firstItemTokens + secondItemTokens)
        assertThat(updatedItems).allMatch { it.initialReviewRequired }
    }

    @Test
    fun `performQaReviewSelectionMarking samples and marks items as QA required`() {
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val itemTokens = createReviewItemStubs(count = 3)
        every { reviewSampler.sampleQaReviews(any(), auditToken) } returns itemTokens

        val sampledCount = service.performQaReviewSelectionMarking(writeSession, auditToken)

        assertThat(sampledCount).isEqualTo(3)
        assertThat(updatedItems.map { it.token }).containsExactlyInAnyOrderElementsOf(itemTokens)
        assertThat(updatedItems).allMatch { it.qaReviewRequired }
    }

    @Test
    fun `performQaReviewSelectionMarking returns zero and marks no items when sampler selects none`() {
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        every { reviewSampler.sampleQaReviews(any(), auditToken) } returns listOf()

        val sampledCount = service.performQaReviewSelectionMarking(writeSession, auditToken)

        assertThat(sampledCount).isEqualTo(0)
        assertThat(updatedItems).isEmpty()
    }

    private fun stubEligibleAudits(
        brandTokens: Set<Token<BRAND>>,
        vararg auditTokens: Token<MSRP_REVIEW_AUDIT>,
    ) {
        val dbAudits = mutableListOf<DbMsrpReviewAudit>()
        for (auditToken in auditTokens) {
            val dbAudit = mockk<DbMsrpReviewAudit>()
            every { dbAudit.token } returns auditToken
            dbAudits += dbAudit
        }
        every {
            MsrpReviewAuditQueries.findByBrandTokensAndStates(
                any(),
                eq(brandTokens),
                eq(setOf(MsrpReviewAuditState.IN_INITIAL_REVIEW)),
                eq(false),
            )
        } returns dbAudits
    }

    private fun createReviewItemStubs(count: Int): List<Token<MSRP_REVIEW_ITEM>> {
        val itemTokens = List(count) { Token.generate<MSRP_REVIEW_ITEM>() }
        for (token in itemTokens) {
            val dbItem = mockk<DbMsrpReviewItem>()
            every { dbItem.token } returns token
            var initialReviewRequired = false
            every { dbItem.initialReviewRequired } answers { initialReviewRequired }
            every { dbItem.initialReviewRequired = any() } answers { initialReviewRequired = firstArg() }
            var qaReviewRequired = false
            every { dbItem.qaReviewRequired } answers { qaReviewRequired }
            every { dbItem.qaReviewRequired = any() } answers { qaReviewRequired = firstArg() }
            itemStubsByToken[token] = dbItem
        }
        return itemTokens
    }
}
