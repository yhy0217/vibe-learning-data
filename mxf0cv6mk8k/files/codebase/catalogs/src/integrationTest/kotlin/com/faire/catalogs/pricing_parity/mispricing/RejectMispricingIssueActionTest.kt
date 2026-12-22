package com.faire.catalogs.pricing_parity.mispricing
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brand.catalog.client.FakeInternalBrandCatalogFlagServiceApi
import com.faire.brands.BrandEvent
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssueTable
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppealTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.jobs.RejectProductUniverseProductOptionPricesJob
import com.faire.catalogs.pricing_parity.rejectMispricingIssues
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.pricing.CorePricingResolutionSettings.MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON
import com.faire.product.pricing.CorePricingResolutionSettings.MSRP_BRAND_LEVEL_APPEALS_260921
import com.faire.proto.data.BrandCatalogFlagRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.product.pricing.MispricingRejectReasonRequiredFields
import com.faire.proto.data.product.pricing.MispricingRejectRequiredFieldsConfig
import com.faire.proto.data.product.pricing.RejectMispricingIssueRequest
import com.faire.proto.data.product.pricing.RejectMispricingIssueResponse
import com.faire.proto.data.product.pricing.RequiredMispricingFeedbackField
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXPECTED_REJECT_NOT_FOUND_MESSAGE =
    "One or more product_universe_product_option_price_tokens were not found as " +
        "pending mispricing issues for this brand."
private const val EXPECTED_EMPTY_TOKEN_LIST_MESSAGE =
    "product_universe_product_option_price_tokens must not be empty"
private const val EXPECTED_CANNOT_REJECT_REQUIRED_ISSUES_MESSAGE =
    "Cannot reject Required issues"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RejectMispricingIssueActionTest {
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
    private lateinit var poppFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var internalBrandCatalogFlagServiceApi: FakeInternalBrandCatalogFlagServiceApi

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        capabilitiesClient.reset()
        internalBrandCatalogFlagServiceApi.reset()
        jobPublisher.clearJobs<RejectProductUniverseProductOptionPricesJob>()
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
        product = testScenario.product
        capabilitiesClient.addUserCapability(
            brandUserTester.basicUser.token!!.toToken<USER>(),
            CapabilityEnum.VIEW_BRAND_PRODUCTS,
        )
    }

    @Test
    fun `publishes one rejection job for all pending tokens and leaves rows pending until handler runs`() {
        val product2 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val product3 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)

        val pendingTokens = transactor.callPrimary { session ->
            listOf(product, product2, product3).map { p ->
                poppFactory.create(
                    session = session,
                    productOptionToken = p.options.single().token!!.toToken(),
                    productToken = p.token!!.toToken(),
                    brandToken = brand.token,
                    referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime(),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                ).token
            }
        }

        val response = brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = pendingTokens.map { it.id },
            ),
        )

        assertThat(response).isEqualTo(RejectMispricingIssueResponse())

        val publishedJobs = jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(productUniverseProductOptionPriceTokens)
                .containsExactlyInAnyOrderElementsOf(pendingTokens)
        }

        transactor.callPrimaryReadOnly { session ->
            // No feedback data was submitted, so no feedback row is created.
            assertThat(
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                    addEq(feedback.brandToken, brand.token)
                }.rowCount(),
            ).isEqualTo(0L)
            for (productUniverseProductOptionPriceToken in pendingTokens) {
                // The feedback–issue join rows are only populated once the handler runs, so still 0.
                assertThat(
                    session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                        addEq(feedbackIssue.cid.productUniverseProductOptionPriceToken, productUniverseProductOptionPriceToken)
                    }.rowCount(),
                ).isEqualTo(0L)
                val dbProductUniverseProductOptionPrice =
                    ProductUniverseProductOptionPriceQueries.findByToken(session, productUniverseProductOptionPriceToken)
                assertThat(dbProductUniverseProductOptionPrice.status)
                    .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            }
        }
    }

    @Test
    fun `creates one feedback row and publishes job linking issues to it`() {
        val pendingToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            ).token
        }

        val productUrl = "https://brand.example.com/p"
        val response = brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(pendingToken.id),
                reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                textReason = "different strategy on Faire",
                issueFeedbackEntries = listOf(
                    RejectMispricingIssueRequest.MispricingIssueFeedbackEntry(
                        productUniverseProductOptionPriceToken = pendingToken.id,
                        productUrl = productUrl,
                    ),
                ),
            ),
        )

        assertThat(response).isEqualTo(RejectMispricingIssueResponse())

        // Exactly one feedback row is created synchronously by the service.
        val feedbackToken = transactor.callPrimaryReadOnly { session ->
            val feedbacks = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brand.token)
            }.list()
            assertThat(feedbacks).hasSize(1)
            with(feedbacks.single()) {
                assertThat(reasons)
                    .containsExactly(CatalogMispricingResolutionReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE)
                assertThat(textReason).isEqualTo("different strategy on Faire")
            }
            feedbacks.single().token
        }

        val publishedJobs = jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(mispricingResolutionFeedbackToken).isEqualTo(feedbackToken)
            assertThat(feedbackProductUrlByToken).containsExactly(entry(pendingToken, productUrl))
        }

        // Issues are linked only once the handler runs, so the join table is still empty and rows stay pending.
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                    addEq(feedbackIssue.cid.productUniverseProductOptionPriceToken, pendingToken)
                }.rowCount(),
            ).isEqualTo(0L)
            assertThat(ProductUniverseProductOptionPriceQueries.findByToken(session, pendingToken).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `does not create feedback when egregious enforcement is disabled`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val pendingToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            ).token
        }

        brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(pendingToken.id),
                reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                textReason = "different strategy on Faire",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                    addEq(feedback.brandToken, brand.token)
                }.rowCount(),
            ).isEqualTo(0L)
        }
        assertThat(
            jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>().single()
                .mispricingResolutionFeedbackToken,
        ).isNull()
    }

    @Test
    fun `returns not found when any token is not pending and leaves rows unchanged`() {
        val (pendingToken, resolvedToken) = transactor.callPrimary { session ->
            val pending = poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "page-pending",
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            ).token
            val resolved = poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "page-resolved",
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            ).token
            pending to resolved
        }

        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(pendingToken.id, resolvedToken.id),
                ),
            )
        }.isNotFound()
            .hasMessage(EXPECTED_REJECT_NOT_FOUND_MESSAGE)

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbPending = ProductUniverseProductOptionPriceQueries.findByToken(session, pendingToken)
            assertThat(dbPending.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            val dbResolved = ProductUniverseProductOptionPriceQueries.findByToken(session, resolvedToken)
            assertThat(dbResolved.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
        }
    }

    @Test
    fun `returns bad request when token list is empty`() {
        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(RejectMispricingIssueRequest())
        }.isBadRequest()
            .hasMessage(EXPECTED_EMPTY_TOKEN_LIST_MESSAGE)

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()
    }

    @Test
    fun `returns not found when row is no longer pending`() {
        val poppToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            ).token
        }

        transactor.callPrimary { session ->
            val dbProductUniverseProductOptionPrice =
                ProductUniverseProductOptionPriceQueries.findByToken(session, poppToken)
            dbProductUniverseProductOptionPrice.transitionStatus(
                session,
                ProductUniverseProductOptionPriceStatus.RESOLVED,
                clock,
            )
        }

        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(poppToken.id),
                ),
            )
        }.isNotFound()
            .hasMessage(EXPECTED_REJECT_NOT_FOUND_MESSAGE)

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice =
                ProductUniverseProductOptionPriceQueries.findByToken(session, poppToken)
            assertThat(dbProductUniverseProductOptionPrice.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
        }
    }

    @Test
    fun `throws bad request when brand-level appeals is on and any selected issue is egregious`() {
        val egregiousToken = createEgregiousPricingIssueToken()

        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(egregiousToken.id),
                    reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                    issueFeedbackEntries = listOf(
                        RejectMispricingIssueRequest.MispricingIssueFeedbackEntry(
                            productUniverseProductOptionPriceToken = egregiousToken.id,
                            productUrl = "https://brand.example.com/egregious",
                        ),
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessage(EXPECTED_CANNOT_REJECT_REQUIRED_ISSUES_MESSAGE)

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()
        assertThat(internalBrandCatalogFlagServiceApi.invocations).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { a ->
                    addEq(a.brandToken, brand.token)
                }.rowCount(),
            ).isEqualTo(0L)
        }
    }

    @Test
    fun `throws bad request when brand-level appeals is on and selection mixes egregious and non-egregious`() {
        val egregiousToken = createEgregiousPricingIssueToken()
        val nonEgregiousToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = false,
            ).token
        }

        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(egregiousToken.id, nonEgregiousToken.id),
                ),
            )
        }.isBadRequest()
            .hasMessage(EXPECTED_CANNOT_REJECT_REQUIRED_ISSUES_MESSAGE)

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()
    }

    @Test
    fun `blocks egregious reject when brand-level appeals is on even if egregious enforcement is off`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val egregiousToken = createEgregiousPricingIssueToken()

        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(egregiousToken.id),
                ),
            )
        }.isBadRequest()
            .hasMessage(EXPECTED_CANNOT_REJECT_REQUIRED_ISSUES_MESSAGE)

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()
    }

    @Test
    fun `throws bad request when egregious prices are present but no reasons submitted`() {
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, false)
        val egregiousToken = createEgregiousPricingIssueToken()

        assertThatThrownBy {
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(egregiousToken.id),
                ),
            )
        }.isBadRequest()
            .hasMessage("at least one feedback reason is required")

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()
    }

    @Test
    fun `throws bad request when egregious reason requires product URL but only text provided`() {
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, false)
        val egregiousToken = createEgregiousPricingIssueToken()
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
            brandUserTester.rejectMispricingIssues(
                RejectMispricingIssueRequest(
                    productUniverseProductOptionPriceTokens = listOf(egregiousToken.id),
                    reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                    textReason = "I will update the price",
                ),
            )
        }.isBadRequest()
            .hasMessage("a product URL is required for the selected feedback reason")

        assertThat(jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()).isEmpty()
    }

    @Test
    fun `creates feedback and appeal rows synchronously when egregious prices are present with feedback`() {
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, false)
        val egregiousToken = createEgregiousPricingIssueToken()
        val productUrl = "https://brand.example.com/egregious"

        brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(egregiousToken.id),
                reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                issueFeedbackEntries = listOf(
                    RejectMispricingIssueRequest.MispricingIssueFeedbackEntry(
                        productUniverseProductOptionPriceToken = egregiousToken.id,
                        productUrl = productUrl,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val feedbacks = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { f ->
                addEq(f.brandToken, brand.token)
            }.list()
            assertThat(feedbacks).hasSize(1)

            val appeals = session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { a ->
                addEq(a.brandToken, brand.token)
                addEq(a.mispricingResolutionFeedbackToken, feedbacks.single().token)
            }.list()
            assertThat(appeals).hasSize(1)
        }

        assertThat(internalBrandCatalogFlagServiceApi.invocations).hasSize(1)
        with(internalBrandCatalogFlagServiceApi.invocations.single()) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(flagReason).isEqualTo(BrandCatalogFlagRequest.Reason.MSRP_APPEAL)
        }
    }

    @Test
    fun `does not create appeal when no egregious prices are present`() {
        val nonEgregiousToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = false,
            ).token
        }

        brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(nonEgregiousToken.id),
                reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { a ->
                    addEq(a.brandToken, brand.token)
                }.rowCount(),
            ).isEqualTo(0L)
        }

        assertThat(internalBrandCatalogFlagServiceApi.invocations).isEmpty()
    }

    @Test
    fun `does not create feedback when no feedback data is provided for non-egregious prices`() {
        val nonEgregiousToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = false,
            ).token
        }

        brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(nonEgregiousToken.id),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                    addEq(feedback.brandToken, brand.token)
                }.rowCount(),
            ).isEqualTo(0L)
        }
        assertThat(
            jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>().single()
                .mispricingResolutionFeedbackToken,
        ).isNull()
    }

    @Test
    fun `chunk jobs carry the selected token set from sampled egregious prices`() {
        settingsMutator.writeSingleValue(MSRP_BRAND_LEVEL_APPEALS_260921, false)
        val egregiousToken = createEgregiousPricingIssueToken()
        val productUrl = "https://brand.example.com/p"

        brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(egregiousToken.id),
                reasons = listOf(MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE),
                issueFeedbackEntries = listOf(
                    RejectMispricingIssueRequest.MispricingIssueFeedbackEntry(
                        productUniverseProductOptionPriceToken = egregiousToken.id,
                        productUrl = productUrl,
                    ),
                ),
            ),
        )

        val publishedJobs = jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().selectedForReviewTokens).containsExactly(egregiousToken)
    }

    @Test
    fun `chunk jobs have null selected tokens when no appeal is created`() {
        val nonEgregiousToken = transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = false,
            ).token
        }

        // No egregious prices → no appeal → no sampled tokens in the chunk job.
        brandUserTester.rejectMispricingIssues(
            RejectMispricingIssueRequest(
                productUniverseProductOptionPriceTokens = listOf(nonEgregiousToken.id),
            ),
        )

        assertThat(
            jobPublisher.publishedJobs<RejectProductUniverseProductOptionPricesJob>().single()
                .selectedForReviewTokens,
        ).isNull()
    }

    private fun createEgregiousPricingIssueToken(): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return transactor.callPrimary { session ->
            poppFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
            ).token
        }
    }
}
