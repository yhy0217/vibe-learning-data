package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewItemTestHelper
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.GetMsrpReviewAuditDetailAction
import com.faire.catalogs.pricing_parity.msrp_review.scenario.GetMsrpReviewAuditDetailActionTestScenario
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewAudit
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetMsrpReviewAuditDetailActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: GetMsrpReviewAuditDetailActionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var msrpReviewItemTestHelper: MsrpReviewItemTestHelper

    private lateinit var scenario: GetMsrpReviewAuditDetailActionTestScenario
    private lateinit var admin: AdminUserTester
    private var initialReviewItemCount: Int = 0

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        admin = scenario.initialReviewer
        initialReviewItemCount =
            scenario.initialReview.pendingReviewTokens.size +
            scenario.initialReview.completedReviewTokens.size +
            scenario.initialReview.escalatedReviewTokens.size
    }

    @Test
    fun `returns audit envelope with correct fields`() {
        val auditToken = scenario.initialReview.auditToken

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        assertThat(response.audit).isNotNull()
        assertThat(response.audit!!.token).isEqualTo(auditToken.id)
        assertThat(response.audit!!.brandToken).isEqualTo(scenario.brand.token.id)
        assertThat(response.audit!!.state).isEqualTo(MsrpReviewAudit.State.IN_INITIAL_REVIEW)
        assertThat(response.audit!!.isPaused).isFalse()
        assertThat(response.audit!!.hasEscalatedItems).isTrue()
        assertThat(response.msrpReviewItems).hasSize(initialReviewItemCount)
    }

    @Test
    fun `audit detail items expose the option sourceUrl and sourceProductOptionName from the backing price`() {
        val auditToken = msrpReviewItemTestHelper.seedAuditWithUnassignedItems(
            brand = scenario.brand,
            count = 2,
        )

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        assertThat(response.msrpReviewItems).hasSize(2)
        assertThat(response.msrpReviewItems).allSatisfy { item ->
            assertThat(item.productOptions.single().sourceUrl)
                .isEqualTo(ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL)
            assertThat(item.productOptions.single().sourceProductOptionName)
                .isEqualTo(ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME)
        }
    }

    @Test
    fun `returns correct BPO and QA pending counts`() {
        val auditToken = scenario.initialReview.auditToken

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        assertThat(response.numberOfItemsRequiringReviewByBpo)
            .isEqualTo(scenario.initialReview.pendingReviewTokens.size.toLong())
        assertThat(response.numberOfItemsRequiringReviewByQa).isEqualTo(0L)
    }

    @Test
    fun `returns correct QA pending count for secondary review audit`() {
        val auditToken = scenario.secondaryReview.auditToken

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        val expectedItemsRequiringQaReview = scenario.secondaryReview.noMatchReviewTokens.size +
            scenario.secondaryReview.noPriceReviewTokens.size +
            scenario.secondaryReview.priceAndCaseSizeReviewTokens.size
        assertThat(response.numberOfItemsRequiringReviewByQa).isEqualTo(expectedItemsRequiringQaReview.toLong())
        // Every secondary-review item went through initial review in the production flow, so none
        // remain pending initial review (BPO).
        assertThat(response.numberOfItemsRequiringReviewByBpo).isEqualTo(0L)
    }

    @Test
    fun `reports hasEscalatedItems when at least one item is currently escalated`() {
        val auditToken = scenario.initialReview.auditToken

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        assertThat(response.audit!!.hasEscalatedItems).isTrue()
    }

    @Test
    fun `paginates correctly and respects page and pageSize`() {
        val auditToken = scenario.initialReview.auditToken
        val totalItems = initialReviewItemCount
        val pageSize = 2
        val expectedPageCount = (totalItems + pageSize - 1) / pageSize

        val page1 = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = 1, pageSize = pageSize)

        assertThat(page1.paginationData?.totalResults).isEqualTo(totalItems.toLong())
        assertThat(page1.paginationData?.pageSize).isEqualTo(pageSize.toLong())
        assertThat(page1.paginationData?.pageNumber).isEqualTo(1L)
        assertThat(page1.paginationData?.pageCount).isEqualTo(expectedPageCount.toLong())
        assertThat(page1.msrpReviewItems).hasSize(pageSize)

        val page2 = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = 2, pageSize = pageSize)

        assertThat(page2.msrpReviewItems).hasSize(pageSize)
    }

    @Test
    fun `escalated items are always ordered first`() {
        val auditToken = scenario.initialReview.auditToken

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        val escalatedTokenIds = scenario.initialReview.escalatedReviewTokens.mapToSet { it.id }
        val itemCount = response.msrpReviewItems.size
        val escalatedCount = scenario.initialReview.escalatedReviewTokens.size

        assertThat(response.msrpReviewItems.take(escalatedCount).map { it.token })
            .containsExactlyInAnyOrderElementsOf(escalatedTokenIds)
        assertThat(response.msrpReviewItems.drop(escalatedCount).take(itemCount - escalatedCount))
            .noneMatch { escalatedTokenIds.contains(it.token) }
    }

    @Test
    fun `defaults to page 1 and page size 25 when params are null`() {
        val auditToken = scenario.initialReview.auditToken

        val response = admin.action<GetMsrpReviewAuditDetailAction>()
            .getMsrpReviewAuditDetail(token = auditToken, page = null, pageSize = null)

        assertThat(response.paginationData?.pageNumber).isEqualTo(1L)
        assertThat(response.paginationData?.pageSize).isEqualTo(25L)
    }

    @Test
    fun `returns 404 for unknown audit token`() {
        assertThatThrownBy {
            admin.action<GetMsrpReviewAuditDetailAction>()
                .getMsrpReviewAuditDetail(
                    token = Token.generate<MSRP_REVIEW_AUDIT>(),
                    page = null,
                    pageSize = null,
                )
        }.isNotFound()
    }
}
