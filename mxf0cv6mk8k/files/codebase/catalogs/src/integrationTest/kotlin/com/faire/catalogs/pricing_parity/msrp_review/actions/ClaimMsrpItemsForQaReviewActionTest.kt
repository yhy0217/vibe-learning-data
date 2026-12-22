package com.faire.catalogs.pricing_parity.msrp_review.actions
import com.faire.api.ApiException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewItemTestHelper
import com.faire.catalogs.pricing_parity.msrp_review.claimItemsForQaReview
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.ClaimMsrpItemsForQaReviewAction
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_BATCH_SIZE
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForQaReviewRequest
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ClaimMsrpItemsForQaReviewActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var msrpReviewItemTestHelper: MsrpReviewItemTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    private lateinit var brand: BrandEvent
    private lateinit var qaReviewer: AdminUserTester
    private lateinit var startOfDay: DateTime

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        qaReviewer = adminUserTesterFactory.create(
            additionalRoles = setOf(UserRole.QA_REVIEWER_OF_MSRP_PRICING),
        )
        startOfDay = clock.currentDateTime().withTimeAtStartOfDay()
    }

    @Test
    fun `fresh reviewer claims a full batch and every item is soft-locked`() {
        val batchSize = settings.get(MSRP_REVIEW_BATCH_SIZE)
        val createdAuditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(
            brand,
            count = batchSize + 2,
        )
        val expectedAssignedAt = clock.currentDateTime()

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        assertThat(response.msrpReviewItems).hasSize(batchSize)
        assertThat(response.auditToken).isEqualTo(createdAuditToken.id)
        assertThat(response.brandToken).isEqualTo(brand.token.id)
        assertThat(response.brandName).isEqualTo(brand.name)
        assertThat(response.msrpReviewItems).allSatisfy { item ->
            assertThat(item.qaReviewerToken).isEqualTo(qaReviewer.basicUser.token)
            assertThat(item.qaReviewAssignedAt).isEqualTo(expectedAssignedAt.millis)
            assertThat(item.productOptions.single().sourceUrl)
                .isEqualTo(ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL)
            assertThat(item.productOptions.single().sourceProductOptionName)
                .isEqualTo(ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME)
        }
    }

    @Test
    fun `reviewer that already holds items in an audit gets them plus a same-audit top-up`() {
        val batchSize = settings.get(MSRP_REVIEW_BATCH_SIZE)
        val auditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(
            brand,
            count = batchSize + 4,
        )
        val originalAssignedAt = DateTime.parse("2026-05-14T10:00:00Z")
        val alreadyAssignedTokens = msrpReviewItemTestHelper.stampQaAssignmentOnFirstN(
            auditToken = auditToken,
            reviewerToken = qaReviewer.basicUser.token!!.toToken(),
            assignedAt = originalAssignedAt,
            count = 3,
        )

        clock.setNow(DateTime.parse("2026-05-14T12:00:00Z"))

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        assertThat(response.msrpReviewItems).hasSize(batchSize)
        assertThat(response.msrpReviewItems.map { it.token!!.toToken<MSRP_REVIEW_ITEM>() })
            .containsAll(alreadyAssignedTokens)
        response.msrpReviewItems.forEach { item ->
            assertThat(item.qaReviewerToken).isEqualTo(qaReviewer.basicUser.token)
            assertThat(item.qaReviewAssignedAt).isEqualTo(clock.currentTimeMillis())
        }
        response.msrpReviewItems
            .filter { it.token!!.toToken<MSRP_REVIEW_ITEM>() in alreadyAssignedTokens }
            .forEach { item ->
                assertThat(item.qaReviewerName).isNotNull()
            }
    }

    @Test
    fun `stale assignment past grace window is reassigned to the new reviewer`() {
        val gracePeriodMinutes = settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES)
        val auditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)
        val otherReviewerToken = Token.generate<USER>()
        msrpReviewItemTestHelper.stampQaAssignmentOnFirstN(
            auditToken = auditToken,
            reviewerToken = otherReviewerToken,
            assignedAt = clock.currentDateTime().minusMinutes(gracePeriodMinutes + 30),
            count = 1,
        )
        val claimNow = clock.currentDateTime()

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        assertThat(response.msrpReviewItems).hasSize(1)
        val onlyItem = response.msrpReviewItems.single()
        assertThat(onlyItem.qaReviewerToken).isEqualTo(qaReviewer.basicUser.token)
        assertThat(onlyItem.qaReviewAssignedAt).isEqualTo(claimNow.millis)
    }

    @Test
    fun `still-warm assignment within grace window is not reassigned`() {
        val gracePeriodMinutes = settings.get(MSRP_REVIEW_ASSIGNMENT_GRACE_PERIOD_MINUTES)
        val auditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)
        val otherReviewerToken = Token.generate<USER>()
        msrpReviewItemTestHelper.stampQaAssignmentOnFirstN(
            auditToken = auditToken,
            reviewerToken = otherReviewerToken,
            assignedAt = clock.currentDateTime().minusMinutes(gracePeriodMinutes / 2),
            count = 1,
        )

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        assertThat(response.msrpReviewItems).isEmpty()
        assertThat(response.auditToken).isNull()
    }

    @Test
    fun `paused audits are skipped in favour of unpaused ones`() {
        val pausedAuditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(
            brand,
            count = 3,
            paused = true,
        )
        val activeAuditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(
            brand,
            count = 2,
        )

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        assertThat(response.auditToken).isEqualTo(activeAuditToken.id)
        assertThat(response.auditToken).isNotEqualTo(pausedAuditToken.id)
        assertThat(response.msrpReviewItems).hasSize(2)
    }

    @Test
    fun `reviewsCompletedToday counts only this reviewer's QA reviews completed since startOfDay`() {
        val auditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)
        val startOfDayParam = DateTime.parse("2026-05-14T05:00:00Z")
        val completedAt = DateTime.parse("2026-05-14T15:00:00Z")
        val reviewerToken = qaReviewer.basicUser.token!!.toToken<USER>()
        msrpReviewItemTestHelper.seedCompletedQaReviewsFor(
            auditToken = auditToken,
            reviewerToken = reviewerToken,
            completedAt = completedAt,
            count = 7,
            brand = brand,
        )

        val response = qaReviewer.claimItemsForQaReview(startOfDayParam)

        assertThat(response.reviewsCompletedToday).isEqualTo(7L)
    }

    @Test
    fun `missing startOfDayMillis throws 400`() {
        msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 1)

        assertThatThrownBy {
            qaReviewer.action<ClaimMsrpItemsForQaReviewAction>()
                .claimMsrpItemsForQaReview(ClaimMsrpItemsForQaReviewRequest())
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `no eligible items leaves the response empty and writes nothing`() {
        msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 3, paused = true)

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        assertThat(response.msrpReviewItems).isEmpty()
        assertThat(response.auditToken).isNull()
        assertThat(response.brandToken).isNull()
        assertThat(response.brandName).isNull()
        assertThat(response.pageInAudit).isNull()
        assertThat(response.totalPagesInAudit).isNull()

        transactor.callPrimaryReadOnly { session ->
            val items = session.withoutIndexChecking {
                createYawnCriteria(DbMsrpReviewItemTable) { _ -> }.list()
            }
            assertThat(items).allSatisfy { item ->
                assertThat(item.qaReviewerToken).isNull()
                assertThat(item.qaReviewAssignedAt).isNull()
            }
        }
    }

    @Test
    fun `items with qaReviewRequired false are excluded`() {
        val auditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 2)
        // Seed a non-QA-required item in the same audit.
        msrpReviewItemTestHelper.seedCompletedReviewsFor(
            auditToken = auditToken,
            reviewerToken = Token.generate(),
            completedAt = clock.currentDateTime(),
            count = 1,
            brand = brand,
        )

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        // Only the 2 qaReviewRequired items should be returned.
        assertThat(response.msrpReviewItems).hasSize(2)
        assertThat(response.msrpReviewItems).allSatisfy { item ->
            assertThat(item.qaReviewerToken).isEqualTo(qaReviewer.basicUser.token)
        }
    }

    @Test
    fun `items already QA-reviewed (qaReviewCompletedAt set) are excluded`() {
        val auditToken = msrpReviewItemTestHelper.seedSecondaryReviewAuditWithQaRequiredItems(brand, count = 2)
        // Mark one of the QA-required items as already QA-reviewed.
        msrpReviewItemTestHelper.seedCompletedQaReviewsFor(
            auditToken = auditToken,
            reviewerToken = Token.generate(),
            completedAt = clock.currentDateTime().minusHours(1),
            count = 1,
            brand = brand,
        )

        val response = qaReviewer.claimItemsForQaReview(startOfDay)

        // Only the 2 unreviewed QA-required items should be returned; the completed one is excluded.
        assertThat(response.msrpReviewItems).hasSize(2)
        assertThat(response.msrpReviewItems).allSatisfy { item ->
            assertThat(item.qaReviewCompletedAt).isNull()
        }
    }
}
