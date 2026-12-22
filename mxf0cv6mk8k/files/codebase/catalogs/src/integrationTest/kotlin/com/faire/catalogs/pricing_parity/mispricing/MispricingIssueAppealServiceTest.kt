package com.faire.catalogs.pricing_parity.mispricing
import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.HIDE
import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.brand.catalog.client.FakeInternalBrandCatalogFlagServiceApi
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssueTable
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.MsrpAppealProductOptionOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueAppealService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpViolationAppealUniqueConstraint
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.data.AlertBannerType.MSRP_EGREGIOUS_PRICING_ENFORCEMENT
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesResponse
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_URL = "https://brand.example.com/evidence"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingIssueAppealServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var mispricingIssueAppealService: MispricingIssueAppealService

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var internalBrandCatalogFlagServiceApi: FakeInternalBrandCatalogFlagServiceApi

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        internalBrandCatalogFlagServiceApi.reset()
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, true)
        settingsMutator.writeSingleValue(MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT, 5)
    }

    @Test
    fun `appeals out-of-window egregious issues and leaves non-egregious issues pending and unlinked`() {
        val outOfWindowCapturedAt = clock.currentDateTime().minusDays(31)
        val outOfWindowEgregiousToken =
            createPendingTokens(isEgregious = true, capturedAt = outOfWindowCapturedAt).single()
        val outOfWindowNonEgregiousToken =
            createPendingTokens(isEgregious = false, capturedAt = outOfWindowCapturedAt).single()
        val inWindowNonEgregiousToken = createPendingTokens(isEgregious = false).single()

        val response = appealAll()

        assertThat(response.processedIssueCount).isEqualTo(1)
        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                outOfWindowEgregiousToken to APPEALED,
                outOfWindowNonEgregiousToken to PENDING,
                inWindowNonEgregiousToken to PENDING,
            ),
        )
        assertThat(feedbackIssues().map { it.productUniverseProductOptionPriceToken })
            .containsExactly(outOfWindowEgregiousToken)
    }

    @Test
    fun `leaves underpriced issues pending and unlinked`() {
        val overpricedEgregiousToken = createPendingTokens(isEgregious = true).single()
        val underpricedEgregiousToken = createPendingTokens(
            isEgregious = true,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        ).single()
        val underpricedNonEgregiousToken = createPendingTokens(
            isEgregious = false,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        ).single()

        val response = appealAll()

        assertThat(response.processedIssueCount).isEqualTo(1)
        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                overpricedEgregiousToken to APPEALED,
                underpricedEgregiousToken to PENDING,
                underpricedNonEgregiousToken to PENDING,
            ),
        )
        assertThat(feedbackIssues().map { it.productUniverseProductOptionPriceToken })
            .containsExactly(overpricedEgregiousToken)
    }

    @Test
    fun `returns bad request when the only egregious pending issues are underpriced`() {
        val underpricedEgregiousToken = createPendingTokens(
            isEgregious = true,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        ).single()
        val overpricedNonEgregiousToken = createPendingTokens(isEgregious = false).single()

        assertThatThrownBy { appealAll() }
            .isBadRequest()
            .hasMessage("no egregious pending mispricing issues to appeal")

        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                underpricedEgregiousToken to PENDING,
                overpricedNonEgregiousToken to PENDING,
            ),
        )
    }

    @Test
    fun `leaves pending issues of other brands untouched`() {
        val otherBrandToken = Token.generate<BRAND>()
        val otherBrandPriceTokens = listOf(true, false).map { isEgregious ->
            pricingIssueTestHelper.createPricingIssueTokens(
                brandToken = otherBrandToken,
                capturedAt = clock.currentDateTime(),
                status = PENDING,
                isEgregious = isEgregious,
            ).single()
        }
        val egregiousToken = createPendingTokens(isEgregious = true).single()

        val response = appealAll()

        assertThat(response.processedIssueCount).isEqualTo(1)
        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(mapOf(egregiousToken to APPEALED))
        assertThat(statusesByToken(otherBrandToken))
            .containsExactlyInAnyOrderEntriesOf(otherBrandPriceTokens.associateWith { PENDING })
    }

    @Test
    fun `leaves issues that are not pending untouched`() {
        val pendingEgregiousToken = createPendingTokens(isEgregious = true).single()
        val expectedStatusByNonPendingToken = listOf(
            ProductUniverseProductOptionPriceStatus.RESOLVED,
            ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            ProductUniverseProductOptionPriceStatus.REJECTED,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            ProductUniverseProductOptionPriceStatus.STALE,
        ).associateBy { status ->
            pricingIssueTestHelper.createPricingIssueTokens(
                brandToken = brandToken,
                capturedAt = clock.currentDateTime(),
                status = status,
                isEgregious = true,
            ).single()
        }

        val response = appealAll()

        assertThat(response.processedIssueCount).isEqualTo(1)
        assertThat(statusesByToken())
            .containsExactlyInAnyOrderEntriesOf(expectedStatusByNonPendingToken + (pendingEgregiousToken to APPEALED))
    }

    @Test
    fun `appeals every egregious pending issue across multiple lock chunks`() {
        val egregiousTokens = createPendingTokens(isEgregious = true, count = 120)
        val nonEgregiousTokens = createPendingTokens(isEgregious = false, count = 30)

        val response = appealAll()

        assertThat(response.processedIssueCount).isEqualTo(120)
        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            egregiousTokens.associateWith { APPEALED } + nonEgregiousTokens.associateWith { PENDING },
        )
        assertThat(feedbackIssues()).hasSize(120)
        with(internalBrandCatalogFlagServiceApi.invocations.single()) {
            assertThat(adminComment).isEqualTo("#msrp_enforcement_appeal with 120 appealed price violations.")
        }
    }

    @Test
    fun `selects the URL-backed price for review over a large cluster on one product`() {
        settingsMutator.writeSingleValue(MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT, 1)
        createPendingTokens(isEgregious = true, count = 30, productToken = Token.generate<PRODUCT>())
        val urlBackedToken = createPendingTokens(isEgregious = true).single()

        appealAll(productUrlByToken = mapOf(urlBackedToken to PRODUCT_URL))

        val feedbackIssues = feedbackIssues()
        val selectedForReviewTokens = feedbackIssues
            .filter { it.isSelectedForReview == true }
            .map { it.productUniverseProductOptionPriceToken }
        assertThat(selectedForReviewTokens).containsExactly(urlBackedToken)
        assertThat(feedbackIssues.single { it.productUniverseProductOptionPriceToken == urlBackedToken }.productUrl)
            .isEqualTo(PRODUCT_URL)
    }

    @Test
    fun `drops product URLs for price tokens that did not transition`() {
        val egregiousToken = createPendingTokens(isEgregious = true).single()
        val untransitionedToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()

        appealAll(productUrlByToken = mapOf(untransitionedToken to PRODUCT_URL))

        assertThat(feedbackIssues().map { it.productUniverseProductOptionPriceToken }).containsExactly(egregiousToken)
    }

    @Test
    fun `publishes the egregious banner HIDE after the appeal commits`() {
        createPendingTokens(isEgregious = true)
        eventBus.clearAllEvents()

        appealAll()

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.type).isEqualTo(MSRP_EGREGIOUS_PRICING_ENFORCEMENT)
        assertThat(event.brandToken).isEqualTo(brandToken)
        assertThat(event.operation).isEqualTo(HIDE)
    }

    @Test
    fun `approving an appeal rejects the brand's appealed and pending issues and records the decision`() {
        val appealedTokens = createIssueTokens(status = APPEALED, count = 120)
        val midReviewPendingTokens = createIssueTokens(status = PENDING, count = 30)
        val resolvedToken = createIssueTokens(status = ProductUniverseProductOptionPriceStatus.RESOLVED).single()
        val otherBrandToken = Token.generate<BRAND>()
        val otherBrandPendingToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = otherBrandToken,
            capturedAt = clock.currentDateTime(),
            status = PENDING,
            isEgregious = true,
        ).single()
        val appealToken = seedAppeal()
        val decidedByUserToken = Token.generate<USER>()

        mispricingIssueAppealService.decideAppealForBrand(
            appealToken = appealToken,
            decision = CatalogMsrpAppealDecision.APPROVED,
            outcomesByPriceToken = mapOf(),
            decidedByUserToken = decidedByUserToken,
            adminComment = "Approved brand-wide",
        )

        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            (appealedTokens + midReviewPendingTokens).associateWith { REJECTED } +
                (resolvedToken to ProductUniverseProductOptionPriceStatus.RESOLVED),
        )
        assertThat(statusesByToken(otherBrandToken)).containsExactlyEntriesOf(mapOf(otherBrandPendingToken to PENDING))
        transactor.callPrimaryReadOnly { session ->
            with(MsrpViolationAppealQueries.findByToken(session, appealToken)) {
                assertThat(decision).isEqualTo(CatalogMsrpAppealDecision.APPROVED)
                assertThat(this.decidedByUserToken).isEqualTo(decidedByUserToken)
                assertThat(adminNote).isEqualTo("Approved brand-wide")
                assertThat(decidedAt).isNotNull()
            }
        }
    }

    @Test
    fun `approving an appeal leaves underpriced issues untouched`() {
        val overpricedAppealedToken = createIssueTokens(status = APPEALED).single()
        val underpricedStatusByToken = listOf(PENDING, APPEALED).associateBy { status ->
            pricingIssueTestHelper.createPricingIssueTokens(
                brandToken = brandToken,
                capturedAt = clock.currentDateTime(),
                status = status,
                issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
                isEgregious = true,
            ).single()
        }
        val appealToken = seedAppeal()

        mispricingIssueAppealService.decideAppealForBrand(
            appealToken = appealToken,
            decision = CatalogMsrpAppealDecision.APPROVED,
            outcomesByPriceToken = mapOf(),
            decidedByUserToken = Token.generate<USER>(),
            adminComment = null,
        )

        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            underpricedStatusByToken + (overpricedAppealedToken to REJECTED),
        )
    }

    @Test
    fun `rejecting an appeal reopens appealed issues and leaves pending issues pending`() {
        val appealedToken = createIssueTokens(status = APPEALED).single()
        val acceptedAppealedToken = createIssueTokens(status = APPEALED).single()
        val midReviewPendingToken = createIssueTokens(status = PENDING).single()
        val appealToken = seedAppeal()

        mispricingIssueAppealService.decideAppealForBrand(
            appealToken = appealToken,
            decision = CatalogMsrpAppealDecision.REJECTED,
            outcomesByPriceToken = mapOf(acceptedAppealedToken to MsrpAppealProductOptionOutcome.ACCEPTED),
            decidedByUserToken = Token.generate<USER>(),
            adminComment = null,
        )

        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                appealedToken to PENDING,
                acceptedAppealedToken to REJECTED,
                midReviewPendingToken to PENDING,
            ),
        )
    }

    @Test
    fun `a reviewed REJECTED outcome keeps an issue enforced when the appeal is approved`() {
        val rejectedAppealedToken = createIssueTokens(status = APPEALED).single()
        val rejectedPendingToken = createIssueTokens(status = PENDING).single()
        val unreviewedAppealedToken = createIssueTokens(status = APPEALED).single()
        val appealToken = seedAppeal()

        mispricingIssueAppealService.decideAppealForBrand(
            appealToken = appealToken,
            decision = CatalogMsrpAppealDecision.APPROVED,
            outcomesByPriceToken = mapOf(
                rejectedAppealedToken to MsrpAppealProductOptionOutcome.REJECTED,
                rejectedPendingToken to MsrpAppealProductOptionOutcome.REJECTED,
            ),
            decidedByUserToken = Token.generate<USER>(),
            adminComment = null,
        )

        assertThat(statusesByToken()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                rejectedAppealedToken to PENDING,
                rejectedPendingToken to PENDING,
                unreviewedAppealedToken to REJECTED,
            ),
        )
    }

    @Test
    fun `deciding an already decided appeal returns conflict and transitions nothing`() {
        val appealedToken = createIssueTokens(status = APPEALED).single()
        val appealToken = seedAppeal()
        mispricingIssueAppealService.decideAppealForBrand(
            appealToken = appealToken,
            decision = CatalogMsrpAppealDecision.REJECTED,
            outcomesByPriceToken = mapOf(),
            decidedByUserToken = Token.generate<USER>(),
            adminComment = null,
        )

        assertThatThrownBy {
            mispricingIssueAppealService.decideAppealForBrand(
                appealToken = appealToken,
                decision = CatalogMsrpAppealDecision.APPROVED,
                outcomesByPriceToken = mapOf(),
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
            )
        }.isConflict("Appeal already has decision set to REJECTED")

        assertThat(statusesByToken()).containsExactlyEntriesOf(mapOf(appealedToken to PENDING))
    }

    @Test
    fun `a second open appeal for the brand violates the open-appeal unique index`() {
        seedAppeal()

        assertThatThrownBy { seedAppeal() }
            .matches { MsrpViolationAppealUniqueConstraint.isOpenAppealBrandTokenViolation(it) }
    }

    @Test
    fun `a decided appeal does not block a new open appeal for the brand`() {
        val decidedAppealToken = seedAppeal()
        mispricingIssueAppealService.decideAppealForBrand(
            appealToken = decidedAppealToken,
            decision = CatalogMsrpAppealDecision.REJECTED,
            outcomesByPriceToken = mapOf(),
            decidedByUserToken = Token.generate<USER>(),
            adminComment = null,
        )

        val openAppealToken = seedAppeal()

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpViolationAppealQueries.findByToken(session, openAppealToken).decision).isNull()
        }
    }

    private fun seedAppeal(): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        return transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
            )
            appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = feedback.token,
            ).token
        }
    }

    private fun createIssueTokens(
        status: ProductUniverseProductOptionPriceStatus,
        count: Int = 1,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        return pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = status,
            count = count,
            isEgregious = true,
        )
    }

    private fun appealAll(
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String> = mapOf(),
    ): AppealAllMispricingIssuesResponse {
        return mispricingIssueAppealService.appealAll(
            brandToken = brandToken,
            userToken = Token.generate<USER>(),
            reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
            textReason = null,
            productUrlByToken = productUrlByToken,
        )
    }

    private fun createPendingTokens(
        isEgregious: Boolean,
        capturedAt: DateTime = clock.currentDateTime(),
        count: Int = 1,
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        return pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = capturedAt,
            status = PENDING,
            count = count,
            productToken = productToken,
            issueType = issueType,
            isEgregious = isEgregious,
        )
    }

    private fun statusesByToken(
        pricesBrandToken: Token<BRAND> = brandToken,
    ): Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, ProductUniverseProductOptionPriceStatus> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
                addEq(prices.brandToken, pricesBrandToken)
            }.list().associate { it.token to it.status }
        }
    }

    private fun feedbackIssues(): List<LinkedFeedbackIssue> {
        return transactor.callPrimaryReadOnly { session ->
            val feedback = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brandToken)
            }.list().single()
            session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                addEq(feedbackIssue.cid.mispricingResolutionFeedbackToken, feedback.token)
            }.list().map { feedbackIssue ->
                LinkedFeedbackIssue(
                    productUniverseProductOptionPriceToken = feedbackIssue.productUniverseProductOptionPriceToken,
                    productUrl = feedbackIssue.productUrl,
                    isSelectedForReview = feedbackIssue.isSelectedForReview,
                )
            }
        }
    }

    private data class LinkedFeedbackIssue(
        val productUniverseProductOptionPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val productUrl: String?,
        val isSelectedForReview: Boolean?,
    )
}
