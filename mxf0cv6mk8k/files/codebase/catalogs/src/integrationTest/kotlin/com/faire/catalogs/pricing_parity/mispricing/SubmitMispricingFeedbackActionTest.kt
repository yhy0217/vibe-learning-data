package com.faire.catalogs.pricing_parity.mispricing
import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssueTable
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.submitMispricingFeedback
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SubmitMispricingFeedbackActionTest {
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
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var pricingIssueFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
        product = testScenario.product
    }

    @Test
    fun `successfully persists feedback with reasons and text`() {
        val request = SubmitMispricingFeedbackRequest(
            reasons = listOf(
                MispricingFeedbackReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE,
                MispricingFeedbackReason.NO_TIME_TO_REVIEW,
            ),
            textReason = "My website prices are different intentionally",
        )

        brandUserTester.submitMispricingFeedback(request)

        transactor.callPrimaryReadOnly { session ->
            val dbSaved = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbSaved).isNotNull()
            assertThat(dbSaved!!.brandToken).isEqualTo(brand.token)
            assertThat(dbSaved.userToken).isEqualTo(brand.ownerUserToken)
            assertThat(dbSaved.reasons).containsExactlyInAnyOrder(
                CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE,
                CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW,
            )
            assertThat(dbSaved.textReason).isEqualTo("My website prices are different intentionally")
            assertThat(dbSaved.productUrl).isNull()
        }
    }

    @Test
    fun `persists product_url when supplied`() {
        val productUrl = "https://example.com/p/123"
        val request = SubmitMispricingFeedbackRequest(
            reasons = listOf(MispricingFeedbackReason.NO_TIME_TO_REVIEW),
            productUrl = productUrl,
        )

        brandUserTester.submitMispricingFeedback(request)

        transactor.callPrimaryReadOnly { session ->
            val dbSaved = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbSaved).isNotNull()
            assertThat(dbSaved!!.productUrl).isEqualTo(productUrl)
            assertThat(dbSaved.reasons).containsExactly(CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW)
        }
    }

    @Test
    fun `successfully persists feedback with no reasons or text`() {
        brandUserTester.submitMispricingFeedback(SubmitMispricingFeedbackRequest())

        transactor.callPrimaryReadOnly { session ->
            val dbSaved = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brand.token)
            }.uniqueResult()
            assertThat(dbSaved).isNotNull()
            assertThat(dbSaved!!.reasons).isNull()
            assertThat(dbSaved.textReason).isNull()
            assertThat(dbSaved.productUrl).isNull()
        }
    }

    @Test
    fun `maps all feedback reason types correctly`() {
        brandUserTester.submitMispricingFeedback(
            SubmitMispricingFeedbackRequest(
                reasons = listOf(
                    MispricingFeedbackReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE,
                    MispricingFeedbackReason.REFERENCE_PRICES_NOT_ACCURATE,
                    MispricingFeedbackReason.NO_TIME_TO_REVIEW,
                    MispricingFeedbackReason.MISPRICING_FEEDBACK_REASON_OTHER,
                    MispricingFeedbackReason.MISPRICING_PRICE_ALERTS_USEFUL,
                    MispricingFeedbackReason.MISPRICING_WILL_DO_LATER,
                    MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                    MispricingFeedbackReason.PRODUCTS_DONT_MATCH_WEBSITE,
                    MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE,
                    MispricingFeedbackReason.DETECTED_PRICE_IS_WHOLESALE,
                    MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbSaved = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { feedback ->
                addEq(feedback.brandToken, brand.token)
            }.uniqueResult()

            assertThat(dbSaved!!.reasons).containsExactlyInAnyOrder(
                CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE,
                CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE,
                CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW,
                CatalogMispricingResolutionReason.OTHER,
                CatalogMispricingResolutionReason.MISPRICING_PRICE_ALERTS_USEFUL,
                CatalogMispricingResolutionReason.MISPRICING_WILL_DO_LATER,
                CatalogMispricingResolutionReason.WILL_CHANGE_ON_WEBSITE,
                CatalogMispricingResolutionReason.PRODUCTS_DONT_MATCH_WEBSITE,
                CatalogMispricingResolutionReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE,
                CatalogMispricingResolutionReason.DETECTED_PRICE_IS_WHOLESALE,
                CatalogMispricingResolutionReason.DETECTED_PRICE_IS_PROMOTIONAL,
            )
        }
    }

    @Test
    fun `bulk feedback can link one feedback row to nine pricingIssue rows via join table`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD")

        val pricingIssueTokens = transactor.callPrimary { session ->
            val dbFeedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW),
            )
            (1..9).map { index ->
                pricingIssueFactory.create(
                    session = session,
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    brandToken = brand.token,
                    referenceMsrp = referenceMsrp,
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    pageOptionToken = "page-$index",
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime(),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                ).token
            }.onEach { pricingIssueToken ->
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = dbFeedback.token,
                    productUniverseProductOptionPriceToken = pricingIssueToken,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val feedbackTokensByLookup = pricingIssueTokens.mapToSet { pricingIssueToken ->
                val dbFeedbackIssues = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { mrfi ->
                    addEq(mrfi.cid.productUniverseProductOptionPriceToken, pricingIssueToken)
                }.list()
                assertThat(dbFeedbackIssues).hasSize(1)
                dbFeedbackIssues.single().mispricingResolutionFeedbackToken
            }
            assertThat(feedbackTokensByLookup).hasSize(1)
        }
    }

    @Test
    fun `two feedback rows for same pricingIssue both persist join rows and latest wins on distinct lookup`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val referenceMsrp = FaireMoney(amountCents = 3000L, currency = "USD")

        val (pricingIssueToken, firstFeedbackToken, secondFeedbackToken) = transactor.callPrimary { session ->
            val dbPricingIssue = pricingIssueFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = referenceMsrp,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
            val dbFirstFeedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW),
            )
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = dbFirstFeedback.token,
                productUniverseProductOptionPriceToken = dbPricingIssue.token,
            )
            clock.advance(60_000L)
            val dbSecondFeedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.MISPRICING_WILL_DO_LATER),
            )
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = dbSecondFeedback.token,
                productUniverseProductOptionPriceToken = dbPricingIssue.token,
            )
            Triple(dbPricingIssue.token, dbFirstFeedback.token, dbSecondFeedback.token)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbFeedbackIssuesForPricingIssue = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { mrfi ->
                addEq(mrfi.cid.productUniverseProductOptionPriceToken, pricingIssueToken)
            }.list()
            assertThat(dbFeedbackIssuesForPricingIssue.mapToSet { it.mispricingResolutionFeedbackToken })
                .containsExactlyInAnyOrder(firstFeedbackToken, secondFeedbackToken)

            val feedbackTokensForPricingIssue = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { mrfi ->
                addEq(mrfi.cid.productUniverseProductOptionPriceToken, pricingIssueToken)
            }.list().mapToSet { dbFeedbackIssue -> dbFeedbackIssue.mispricingResolutionFeedbackToken }

            val dbLatestFeedback = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { mrf ->
                addIn(mrf.token, feedbackTokensForPricingIssue)
                orderDesc(mrf.createdAt)
                orderDesc(mrf.token)
            }.maxResults(1).uniqueResult()

            assertThat(dbLatestFeedback).isNotNull()
            assertThat(dbLatestFeedback!!.token).isEqualTo(secondFeedbackToken)
        }
    }

    @Test
    fun `inserts feedback row plus join rows and returns feedbackToken`() {
        val pricingIssueTokens = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = product.options.size,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        brandUserTester.submitMispricingFeedback(
            SubmitMispricingFeedbackRequest(
                reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                productUniverseProductOptionPriceTokens = pricingIssueTokens.map { it.id },
                productUrl = "https://example.com/p/123",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val feedbackRows = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { f ->
                addEq(f.brandToken, brand.token)
            }.list()
            assertThat(feedbackRows).hasSize(1)
            val feedback = feedbackRows.single()
            assertThat(feedback.productUrl).isEqualTo("https://example.com/p/123")
            assertThat(feedback.reasons).containsExactly(CatalogMispricingResolutionReason.WILL_CHANGE_ON_WEBSITE)

            val dbFeedbackIssues = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { feedbackIssue ->
                addEq(feedbackIssue.cid.mispricingResolutionFeedbackToken, feedback.token)
            }.list()
            assertThat(dbFeedbackIssues.map { it.productUniverseProductOptionPriceToken })
                .containsExactlyInAnyOrderElementsOf(pricingIssueTokens)
        }
    }

    @Test
    fun `rejects pricingIssue tokens that do not belong to brand`() {
        assertThatThrownBy {
            brandUserTester.submitMispricingFeedback(
                SubmitMispricingFeedbackRequest(
                    reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                    productUniverseProductOptionPriceTokens = listOf("nonexistent-pricingIssue-token"),
                ),
            )
        }.isNotFound("Some pricing issues cannot be found for this brand")
    }

    @Test
    fun `allows feedback without pricingIssue tokens`() {
        brandUserTester.submitMispricingFeedback(
            SubmitMispricingFeedbackRequest(
                reasons = listOf(MispricingFeedbackReason.NO_TIME_TO_REVIEW),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val feedbackRows = session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackTable) { f ->
                addEq(f.brandToken, brand.token)
            }.list()
            assertThat(feedbackRows).hasSize(1)
        }
    }
}
