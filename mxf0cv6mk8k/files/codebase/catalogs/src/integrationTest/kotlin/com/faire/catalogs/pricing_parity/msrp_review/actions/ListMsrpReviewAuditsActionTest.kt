package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.ListMsrpReviewAuditsAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.pricing_parity.msrp_review.ListMsrpReviewAuditsRequest
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewAudit
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListMsrpReviewAuditsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        admin = adminUserTesterFactory.create()
    }

    @Test
    fun `escalated audits appear before non-escalated audits`() {
        val nonEscalatedBrandToken = brandBuilderProvider.get().build().token
        val escalatedBrandToken = brandBuilderProvider.get().build().token

        val nonEscalatedToken = auditTestHelper.createAudit(brandToken = nonEscalatedBrandToken, hasEscalatedItems = false)
        val escalatedToken = auditTestHelper.createAudit(brandToken = escalatedBrandToken, hasEscalatedItems = true)

        val response = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(),
        )

        val tokens = response.msrpReviewAudits.map { it.token }
        assertThat(tokens.indexOf(escalatedToken.id)).isLessThan(tokens.indexOf(nonEscalatedToken.id))
    }

    @Test
    fun `filters by state`() {
        val initialReviewBrandToken = brandBuilderProvider.get().build().token
        val reviewsCompletedBrandToken = brandBuilderProvider.get().build().token

        val initialReviewToken =
            auditTestHelper.createAudit(brandToken = initialReviewBrandToken, state = MsrpReviewAuditState.IN_INITIAL_REVIEW)
        auditTestHelper.createAudit(brandToken = reviewsCompletedBrandToken, state = MsrpReviewAuditState.REVIEWS_COMPLETED)

        val response = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(states = listOf(MsrpReviewAudit.State.IN_INITIAL_REVIEW)),
        )

        assertThat(response.msrpReviewAudits).hasSize(1)
        val audit = response.msrpReviewAudits.single()
        assertThat(audit.token).isEqualTo(initialReviewToken.id)
        assertThat(audit.brandToken).isEqualTo(initialReviewBrandToken.id)
        assertThat(audit.state).isEqualTo(MsrpReviewAudit.State.IN_INITIAL_REVIEW)
    }

    @Test
    fun `filters by brandToken`() {
        val brand1 = brandBuilderProvider.get().build()
        val brand2 = brandBuilderProvider.get().build()
        val brand1Token = brand1.token
        val brand2Token = brand2.token

        auditTestHelper.createAudit(brandToken = brand1Token)
        auditTestHelper.createAudit(brandToken = brand2Token)

        val response = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(brandToken = brand1Token.id),
        )

        assertThat(response.msrpReviewAudits).allSatisfy { audit ->
            assertThat(audit.brandToken).isEqualTo(brand1Token.id)
        }
        assertThat(response.msrpReviewAudits).hasSize(1)
    }

    @Test
    fun `filters by isPaused`() {
        val notPausedBrandToken = brandBuilderProvider.get().build().token
        val pausedBrandToken = brandBuilderProvider.get().build().token

        auditTestHelper.createAudit(brandToken = notPausedBrandToken, isPaused = false)
        val pausedToken = auditTestHelper.createAudit(brandToken = pausedBrandToken, isPaused = true)

        val response = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(isPaused = true),
        )

        assertThat(response.msrpReviewAudits).hasSize(1)
        val audit = response.msrpReviewAudits.single()
        assertThat(audit.token).isEqualTo(pausedToken.id)
        assertThat(audit.brandToken).isEqualTo(pausedBrandToken.id)
        assertThat(audit.isPaused).isTrue()
    }

    @Test
    fun `filters by hasEscalatedItems`() {
        val notEscalatedBrandToken = brandBuilderProvider.get().build().token
        val escalatedBrandToken = brandBuilderProvider.get().build().token

        auditTestHelper.createAudit(brandToken = notEscalatedBrandToken, hasEscalatedItems = false)
        val escalatedToken = auditTestHelper.createAudit(brandToken = escalatedBrandToken, hasEscalatedItems = true)

        val response = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(hasEscalatedItems = true),
        )

        assertThat(response.msrpReviewAudits).hasSize(1)
        val audit = response.msrpReviewAudits.single()
        assertThat(audit.token).isEqualTo(escalatedToken.id)
        assertThat(audit.brandToken).isEqualTo(escalatedBrandToken.id)
        assertThat(audit.hasEscalatedItems).isTrue()
    }

    @Test
    fun `pagination returns correct paginationData`() {
        repeat(3) {
            auditTestHelper.createAudit(brandToken = brandBuilderProvider.get().build().token)
        }

        val page1 = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 2L),
            ),
        )

        assertThat(page1.paginationData?.totalResults).isEqualTo(3L)
        assertThat(page1.paginationData?.pageSize).isEqualTo(2L)
        assertThat(page1.paginationData?.pageNumber).isEqualTo(1L)
        assertThat(page1.paginationData?.pageCount).isEqualTo(2L)
        assertThat(page1.msrpReviewAudits).hasSize(2)

        val page2 = admin.action<ListMsrpReviewAuditsAction>().listMsrpReviewAudits(
            ListMsrpReviewAuditsRequest(
                paginationData = RequestPaginationData(pageNumber = 2L, pageSize = 2L),
            ),
        )

        assertThat(page2.msrpReviewAudits).hasSize(1)
    }
}
