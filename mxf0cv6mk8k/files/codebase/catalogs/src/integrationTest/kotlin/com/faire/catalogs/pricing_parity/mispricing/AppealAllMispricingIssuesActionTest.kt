package com.faire.catalogs.pricing_parity.mispricing
import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isForbidden
import com.faire.brand.catalog.client.FakeInternalBrandCatalogFlagServiceApi
import com.faire.brands.BrandEvent
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssueTable
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppealTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.appealAllMispricingIssues
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueAppealService.Companion.OPEN_APPEAL_CONFLICT_MESSAGE
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.pricing.CorePricingResolutionSettings.MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.data.BrandCatalogFlagRequest
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesRequest
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesRequest.MispricingIssueFeedbackEntry
import com.faire.proto.data.product.pricing.MispricingRejectReasonRequiredFields
import com.faire.proto.data.product.pricing.MispricingRejectRequiredFieldsConfig
import com.faire.proto.data.product.pricing.RequiredMispricingFeedbackField
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_URL = "https://brand.example.com/evidence"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class AppealAllMispricingIssuesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var internalBrandCatalogFlagServiceApi: FakeInternalBrandCatalogFlagServiceApi

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        capabilitiesClient.reset()
        internalBrandCatalogFlagServiceApi.reset()
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
        capabilitiesClient.addUserCapability(
            brandUserTester.basicUser.token!!.toToken<USER>(),
            CapabilityEnum.VIEW_BRAND_PRODUCTS,
        )
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, true)
        settingsMutator.writeSingleValue(MSRP_APPEAL_PER_APPEAL_REVIEW_LIMIT, 5)
    }

    @Test
    fun `appeals egregious issues with feedback, appeal, and links and leaves non-egregious issues pending`() {
        val egregiousToken = createPendingToken(isEgregious = true)
        val nonEgregiousToken = createPendingToken(isEgregious = false)

        val response = brandUserTester.appealAllMispricingIssues(appealAllRequest(egregiousToken))

        assertThat(response.processedIssueCount).isEqualTo(1)
        assertThat(statusOf(egregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.APPEALED)
        assertThat(statusOf(nonEgregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)

        transactor.callPrimaryReadOnly { session ->
            val feedback = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brand.token)
            }.list().single()
            val appeals = session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeal ->
                addEq(appeal.brandToken, brand.token)
            }.list()
            assertThat(appeals.map { it.mispricingResolutionFeedbackToken }).containsExactly(feedback.token)

            val feedbackIssuesByPriceToken =
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                    addEq(feedbackIssue.cid.mispricingResolutionFeedbackToken, feedback.token)
                }.list().associateBy { it.productUniverseProductOptionPriceToken }
            assertThat(feedbackIssuesByPriceToken.keys).containsExactly(egregiousToken)
            with(feedbackIssuesByPriceToken.getValue(egregiousToken)) {
                assertThat(productUrl).isEqualTo(PRODUCT_URL)
                assertThat(isSelectedForReview).isTrue()
            }
        }

        with(internalBrandCatalogFlagServiceApi.invocations.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(flagReason).isEqualTo(BrandCatalogFlagRequest.Reason.MSRP_APPEAL)
            assertThat(adminComment).isEqualTo("#msrp_enforcement_appeal with 1 appealed price violation.")
        }
    }

    @Test
    fun `returns conflict when brand already has an undecided appeal`() {
        val egregiousToken = createPendingToken(isEgregious = true)
        transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = Token.generate<USER>(),
            )
            appealFactory.create(
                session = session,
                brandToken = brand.token,
                mispricingResolutionFeedbackToken = feedback.token,
            )
        }

        assertThatThrownBy {
            brandUserTester.appealAllMispricingIssues(appealAllRequest(egregiousToken))
        }.isConflict()
            .hasMessage(OPEN_APPEAL_CONFLICT_MESSAGE)

        assertThat(statusOf(egregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        assertThat(internalBrandCatalogFlagServiceApi.invocations).isEmpty()
    }

    @Test
    fun `returns conflict on sequential second appeal-all for the same brand`() {
        val egregiousToken = createPendingToken(isEgregious = true)
        brandUserTester.appealAllMispricingIssues(appealAllRequest(egregiousToken))
        val laterEgregiousToken = createPendingToken(isEgregious = true)

        assertThatThrownBy {
            brandUserTester.appealAllMispricingIssues(appealAllRequest(laterEgregiousToken))
        }.isConflict()
            .hasMessage(OPEN_APPEAL_CONFLICT_MESSAGE)

        assertThat(statusOf(laterEgregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        assertThat(internalBrandCatalogFlagServiceApi.invocations).hasSize(1)
    }

    @Test
    fun `returns forbidden when brand-level appeals setting is off`() {
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, false)
        val egregiousToken = createPendingToken(isEgregious = true)

        assertThatThrownBy {
            brandUserTester.appealAllMispricingIssues(appealAllRequest(egregiousToken))
        }.isForbidden()
            .hasMessage("Brand-level appeals are not enabled for this brand")

        assertThat(statusOf(egregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `returns bad request and rolls back when there are no egregious pending issues`() {
        val nonEgregiousToken = createPendingToken(isEgregious = false)

        assertThatThrownBy {
            brandUserTester.appealAllMispricingIssues(appealAllRequest(nonEgregiousToken))
        }.isBadRequest()
            .hasMessage("no egregious pending mispricing issues to appeal")

        assertThat(statusOf(nonEgregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeal ->
                    addEq(appeal.brandToken, brand.token)
                }.rowCount(),
            ).isEqualTo(0L)
        }
        assertThat(internalBrandCatalogFlagServiceApi.invocations).isEmpty()
    }

    @Test
    fun `returns bad request when required product URL is missing`() {
        val egregiousToken = createPendingToken(isEgregious = true)
        settingsMutator.writeSingleValue(
            MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON,
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            brandUserTester.appealAllMispricingIssues(
                AppealAllMispricingIssuesRequest(
                    reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                    textReason = "will update",
                ),
            )
        }.isBadRequest()
            .hasMessage("a product URL is required for the selected feedback reason")

        assertThat(statusOf(egregiousToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    private fun appealAllRequest(
        urlPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): AppealAllMispricingIssuesRequest {
        return AppealAllMispricingIssuesRequest(
            reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
            issueFeedbackEntries = listOf(
                MispricingIssueFeedbackEntry(
                    productUniverseProductOptionPriceToken = urlPriceToken.id,
                    productUrl = PRODUCT_URL,
                ),
            ),
        )
    }

    private fun createPendingToken(isEgregious: Boolean): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = isEgregious,
        ).single()
    }

    private fun statusOf(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): ProductUniverseProductOptionPriceStatus {
        return transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, token).status
        }
    }
}
