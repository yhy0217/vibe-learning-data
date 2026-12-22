package com.faire.catalogs.pricing_parity.mispricing
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.pricing_parity.listMispricingIssues
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.EgregiousFilter
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.MispricingIssue
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListMispricingIssuesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        product = testScenario.product
        brandUserTester = testScenario.brandUser
    }

    @Test
    fun `returns empty list when no pricing issues exist`() {
        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues).isEmpty()
        assertThat(response.paginationData!!.totalResults).isEqualTo(0L)
    }

    @Test
    fun `returns readyForActionsDueAt when readyForActionsAt is set`() {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE)
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val readyForActionsAt = clock.currentDateTime().minusDays(3)

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
                readyForActionsAt = readyForActionsAt,
            )
        }

        val response = brandUserTester.listMispricingIssues()

        val mispricingIssue = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single()
            .mispricingIssue!!
        assertThat(mispricingIssue.readyForActionsDueAt).isEqualTo(
            readyForActionsAt.plusDays(EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE.toInt()).millis,
        )
    }

    @Test
    fun `returns products with pending mispricing issues`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD")

        transactor.callPrimary { session ->
            priceFactory.create(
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
        }

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues).hasSize(1)
        val productWithIssues = response.productsWithMispricingIssues.single()
        assertThat(productWithIssues.token).isEqualTo(productToken.id)
        assertThat(productWithIssues.productOptionsWithMispricingIssue).hasSize(1)
        val optionWithIssue = productWithIssues.productOptionsWithMispricingIssue.single()
        assertThat(optionWithIssue.productOption!!.token).isEqualTo(productOptionToken.id)
        assertThat(optionWithIssue.mispricingIssue!!.referenceMsrp).isEqualTo(referenceMsrp)
        assertThat(optionWithIssue.mispricingIssue!!.status).isEqualTo(
            MispricingIssue.MispricingIssueStatus.PENDING,
        )
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `products are localized from dynamo in the user's locale`() {
        val productToken = product.token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)
        createPendingIssue(productToken)

        val response = brandUserTesterFactory.signUp(brand, LocaleKey.FRENCH).listMispricingIssues()

        assertThat(response.productsWithMispricingIssues.single().name).isEqualTo("$DYNAMO_PREFIX${product.name}")
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `product options are localized from dynamo in the user's locale`() {
        val variationProduct = productBuilderProvider.get()
            .addVariations("Size", "S")
            .build(brand)
        val productToken = variationProduct.token!!.toToken<PRODUCT>()
        seedFrenchVariationTranslations(productToken)
        createPendingIssue(
            productToken = productToken,
            productOptionToken = variationProduct.options.single().token!!.toToken(),
        )

        val response = brandUserTesterFactory.signUp(brand, LocaleKey.FRENCH).listMispricingIssues()

        val productOption = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single()
            .productOption!!
        assertThat(productOption.displayName).isEqualTo("${DYNAMO_PREFIX}S")
    }

    @Test
    fun `reflects product changes made after a previous read`() {
        val productToken = product.token!!.toToken<PRODUCT>()
        createPendingIssue(productToken)
        brandUserTester.listMispricingIssues()

        transactor.callPrimary { session ->
            ProductQueries.findByToken(session, productToken).setName(
                session = session,
                newName = "Renamed product",
                localeKey = LocaleKey.ENGLISH,
            )
        }

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues.single().name).isEqualTo("Renamed product")
    }

    @Test
    fun `handles pagination correctly`() {
        val product2 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val product3 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)

        transactor.callPrimary { session ->
            listOf(product, product2, product3).forEach { p ->
                priceFactory.create(
                    session = session,
                    productOptionToken = p.options.single().token!!.toToken(),
                    productToken = p.token!!.toToken(),
                    brandToken = brand.token,
                    referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime(),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                )
            }
        }

        val firstPage = brandUserTester.listMispricingIssues(pageNumber = 1, pageSize = 2)
        assertThat(firstPage.productsWithMispricingIssues).hasSize(2)
        assertThat(firstPage.paginationData!!.totalResults).isEqualTo(3L)
        assertThat(firstPage.paginationData!!.pageCount).isEqualTo(2L)

        val secondPage = brandUserTester.listMispricingIssues(pageNumber = 2, pageSize = 2)
        assertThat(secondPage.productsWithMispricingIssues).hasSize(1)
        assertThat(secondPage.paginationData!!.totalResults).isEqualTo(3L)
    }

    @Test
    fun `V2 default status excludes REJECTED and populates popp token`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "p2",
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REJECTED,
            )
        }

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues).hasSize(1)
        assertThat(response.productsWithMispricingIssues.single().productOptionsWithMispricingIssue).hasSize(1)
        val issue = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single().mispricingIssue!!
        assertThat(issue.status).isEqualTo(MispricingIssue.MispricingIssueStatus.PENDING)
        assertThat(issue.productUniverseProductOptionPriceToken).isNotNull()
    }

    @Test
    fun `V2 multi-status returns both PENDING and REJECTED`() {
        val multiOptionProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addVariations("Size", "S", "M")
            .build(brand)
        val productToken = multiOptionProduct.token!!.toToken<PRODUCT>()
        val options = multiOptionProduct.options.sortedBy { it.token }
        val pendingOptionToken = options[0].token!!.toToken<PRODUCT_OPTION>()
        val rejectedOptionToken = options[1].token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = pendingOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
            priceFactory.create(
                session = session,
                productOptionToken = rejectedOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "p2",
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REJECTED,
            )
        }

        val response = brandUserTester.listMispricingIssues(
            statuses = listOf(
                MispricingIssue.MispricingIssueStatus.PENDING,
                MispricingIssue.MispricingIssueStatus.REJECTED,
            ),
        )

        assertThat(response.productsWithMispricingIssues.single().productOptionsWithMispricingIssue).hasSize(2)
    }

    @Test
    fun `V2 dedups multiple rows on the same product option, keeping the most recent capturedAt`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val now = clock.currentDateTime()
        val mostRecentMsrp = FaireMoney(amountCents = 2000L, currency = "USD")

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = now.minusHours(1),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = mostRecentMsrp,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "p2",
                canonicalCrawlToken = null,
                capturedAt = now,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
        }

        val response = brandUserTester.listMispricingIssues(
            statuses = listOf(MispricingIssue.MispricingIssueStatus.PENDING),
        )

        assertThat(response.productsWithMispricingIssues).hasSize(1)
        val optionsWithIssue = response.productsWithMispricingIssues.single().productOptionsWithMispricingIssue
        assertThat(optionsWithIssue).hasSize(1)
        val issue = optionsWithIssue.single().mispricingIssue!!
        assertThat(issue.status).isEqualTo(MispricingIssue.MispricingIssueStatus.PENDING)
        assertThat(issue.referenceMsrp).isEqualTo(mostRecentMsrp)
    }

    @Test
    fun `V2 page size limits distinct products and totalProductCount counts products`() {
        val product2 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val product3 = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)

        transactor.callPrimary { session ->
            listOf(product, product2, product3).forEach { p ->
                priceFactory.create(
                    session = session,
                    productOptionToken = p.options.single().token!!.toToken(),
                    productToken = p.token!!.toToken(),
                    brandToken = brand.token,
                    referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime(),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                )
            }
        }

        val response = brandUserTester.listMispricingIssues(
            pageNumber = 1,
            pageSize = 2,
            statuses = listOf(MispricingIssue.MispricingIssueStatus.PENDING),
        )

        assertThat(response.productsWithMispricingIssues).hasSize(2)
        assertThat(response.totalProductCount).isEqualTo(3)
        assertThat(response.paginationData!!.totalResults).isEqualTo(3L)
    }

    @Test
    fun `V2 paginates by distinct products even when a product has many option rows`() {
        // Regression: previously the page query paginated over raw option rows, so a multi-option
        // product would consume several of the requested page slots and the response could come
        // back with fewer distinct products than the page size.

        val multiOptionProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addVariations("Size", "S", "M", "L")
            .build(brand)
        val secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val thirdProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)

        val referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD")
        // The page query orders by `MAX(ranking_score) DESC, product_token ASC`. Assign distinct
        // ranking scores so the multi-option product is deterministically on the first page,
        // independent of randomly generated product tokens.
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = multiOptionProduct.token!!.toToken(),
            productOptionTokens = multiOptionProduct.options.map { it.token!!.toToken() },
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            referenceMsrp = referenceMsrp,
            rankingScore = 3.0,
        )
        listOf(secondProduct to 2.0, thirdProduct to 1.0).forEach { (p, score) ->
            pricingIssueTestHelper.createPricingIssueTokens(
                brandToken = brand.token,
                productToken = p.token!!.toToken(),
                productOptionTokens = listOf(p.options.single().token!!.toToken()),
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                referenceMsrp = referenceMsrp,
                rankingScore = score,
            )
        }

        val firstPage = brandUserTester.listMispricingIssues(
            pageNumber = 1,
            pageSize = 2,
            statuses = listOf(MispricingIssue.MispricingIssueStatus.PENDING),
        )

        assertThat(firstPage.totalProductCount).isEqualTo(3)
        assertThat(firstPage.paginationData!!.totalResults).isEqualTo(3L)
        assertThat(firstPage.productsWithMispricingIssues).hasSize(2)
        val firstPageMultiOptionProduct = firstPage.productsWithMispricingIssues
            .single { it.token == multiOptionProduct.token }
        assertThat(firstPageMultiOptionProduct.productOptionsWithMispricingIssue).hasSize(3)

        val secondPage = brandUserTester.listMispricingIssues(
            pageNumber = 2,
            pageSize = 2,
            statuses = listOf(MispricingIssue.MispricingIssueStatus.PENDING),
        )

        assertThat(secondPage.totalProductCount).isEqualTo(3)
        assertThat(secondPage.paginationData!!.totalResults).isEqualTo(3L)
        assertThat(secondPage.productsWithMispricingIssues).hasSize(1)
    }

    @Test
    fun `V2 REJECTED row includes latest feedback reject fields`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val productUrl = "https://brand.example/p"

        val poppToken = transactor.callPrimary { session ->
            val dbPopp = priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 4000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REJECTED,
            )
            val dbFirstFeedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.NO_TIME_TO_REVIEW),
                textReason = "first",
                productUrl = null,
            )
            clock.advance(TimeUnit.SECONDS.toMillis(5))
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = dbFirstFeedback.token,
                productUniverseProductOptionPriceToken = dbPopp.token,
            )
            clock.advance(TimeUnit.SECONDS.toMillis(5))
            val dbSecondFeedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE),
                textReason = "second reason",
                productUrl = productUrl,
            )
            clock.advance(TimeUnit.SECONDS.toMillis(5))
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = dbSecondFeedback.token,
                productUniverseProductOptionPriceToken = dbPopp.token,
            )
            dbPopp.token
        }

        val response = brandUserTester.listMispricingIssues(
            statuses = listOf(MispricingIssue.MispricingIssueStatus.REJECTED),
        )

        val issue = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single().mispricingIssue!!
        assertThat(issue.status).isEqualTo(MispricingIssue.MispricingIssueStatus.REJECTED)
        assertThat(issue.productUniverseProductOptionPriceToken).isEqualTo(poppToken.id)
        assertThat(issue.rejectReason).isEqualTo(MispricingFeedbackReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE)
        assertThat(issue.rejectReasonText).isEqualTo("second reason")
        assertThat(issue.rejectReasonProductUrl).isEqualTo(productUrl)
    }

    @Test
    fun `V2 APPEALED row includes latest feedback reject fields`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val productUrl = "https://brand.example/appeal"

        val poppToken = transactor.callPrimary { session ->
            val dbPopp = priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 4000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.APPEALED,
            )
            val dbFeedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE),
                textReason = "appeal reason",
                productUrl = productUrl,
            )
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = dbFeedback.token,
                productUniverseProductOptionPriceToken = dbPopp.token,
            )
            dbPopp.token
        }

        val response = brandUserTester.listMispricingIssues(
            statuses = listOf(MispricingIssue.MispricingIssueStatus.APPEALED),
        )

        val issue = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single().mispricingIssue!!
        assertThat(issue.status).isEqualTo(MispricingIssue.MispricingIssueStatus.APPEALED)
        assertThat(issue.productUniverseProductOptionPriceToken).isEqualTo(poppToken.id)
        assertThat(issue.rejectReason).isEqualTo(MispricingFeedbackReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE)
        assertThat(issue.rejectReasonText).isEqualTo("appeal reason")
        assertThat(issue.rejectReasonProductUrl).isEqualTo(productUrl)
    }

    @Test
    fun `V2 default status excludes REVIEW_REQUIRED rows`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 3500L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            )
        }

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues).isEmpty()
    }

    @Test
    fun `V2 rejects request when status filter includes REVIEW_REQUIRED`() {
        assertThatThrownBy {
            brandUserTester.listMispricingIssues(
                statuses = listOf(MispricingIssue.MispricingIssueStatus.REVIEW_REQUIRED),
            )
        }.isBadRequest("Mispricing issues cannot be filtered by REVIEW_REQUIRED or INVALID status.")
    }

    @Test
    fun `V2 rejects request when status filter includes INVALID`() {
        assertThatThrownBy {
            brandUserTester.listMispricingIssues(
                statuses = listOf(MispricingIssue.MispricingIssueStatus.INVALID),
            )
        }.isBadRequest("Mispricing issues cannot be filtered by REVIEW_REQUIRED or INVALID status.")
    }

    @Test
    fun `egregious filter is ignored when egregious enforcement setting is disabled`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val recentNonEgregiousProduct = createProductWithPricingIssue(
            capturedAt = clock.currentDateTime(),
            isEgregious = false,
        )
        createProductWithPricingIssue(
            capturedAt = clock.currentDateTime().minusDays(31),
            isEgregious = true,
        )

        val response = brandUserTester.listMispricingIssues(
            egregiousFilter = EgregiousFilter.EGREGIOUS_ONLY,
        )

        assertThat(response.productsWithMispricingIssues.map { it.token })
            .containsExactly(recentNonEgregiousProduct.token)
    }

    @Test
    fun `NON_EGREGIOUS_ONLY returns null and false egregious rows within the lookback window`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val nullEgregiousProduct = createProductWithPricingIssue(
            capturedAt = clock.currentDateTime(),
            isEgregious = null,
            rankingScore = 3.0,
        )
        val falseEgregiousProduct = createProductWithPricingIssue(
            capturedAt = clock.currentDateTime(),
            isEgregious = false,
            rankingScore = 2.0,
        )
        createProductWithPricingIssue(
            capturedAt = clock.currentDateTime(),
            isEgregious = true,
            rankingScore = 10.0,
        )
        createProductWithPricingIssue(
            capturedAt = clock.currentDateTime().minusDays(31),
            isEgregious = false,
            rankingScore = 1.0,
        )

        val response = brandUserTester.listMispricingIssues(
            egregiousFilter = EgregiousFilter.NON_EGREGIOUS_ONLY,
        )

        assertThat(response.productsWithMispricingIssues.map { it.token })
            .containsExactly(nullEgregiousProduct.token, falseEgregiousProduct.token)
    }

    @Test
    fun `EGREGIOUS_ONLY returns egregious rows without the lookback window`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val oldEgregiousProduct = createProductWithPricingIssue(
            capturedAt = clock.currentDateTime().minusDays(31),
            isEgregious = true,
        )
        createProductWithPricingIssue(
            capturedAt = clock.currentDateTime(),
            isEgregious = false,
        )

        val response = brandUserTester.listMispricingIssues(
            egregiousFilter = EgregiousFilter.EGREGIOUS_ONLY,
        )

        assertThat(response.productsWithMispricingIssues.map { it.token })
            .containsExactly(oldEgregiousProduct.token)
    }

    @Test
    fun `lists an extended brand's issue captured before the lookback with the stored deadline`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val storedDeadline = clock.currentDateTime().plusDays(3)
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(45),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
                readyForActionsAt = readyForActionsAt,
            )
        }
        cycleTestHelper.createOpenMsrpCycle(brand.token, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)

        val response = brandUserTester.listMispricingIssues()

        val mispricingIssue = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single()
            .mispricingIssue!!
        assertThat(mispricingIssue.readyForActionsDueAt).isEqualTo(storedDeadline.millis)
    }

    @Test
    fun `BOTH returns egregious first and orders egregious option issue first`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val egregiousProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addVariations("Size", "S", "M")
            .build(brand)
        val nonEgregiousProduct = createProductWithPricingIssue(
            capturedAt = clock.currentDateTime(),
            isEgregious = false,
            rankingScore = 100.0,
        )
        val egregiousReferenceMsrp = FaireMoney(amountCents = 4444L, currency = "USD")
        val nonEgregiousReferenceMsrp = FaireMoney(amountCents = 2222L, currency = "USD")
        val productToken = egregiousProduct.token!!.toToken<PRODUCT>()
        val productOptionTokens = egregiousProduct.options.map { it.token!!.toToken<PRODUCT_OPTION>() }

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionTokens[0],
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = egregiousReferenceMsrp,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "egregious",
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(31),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = 1.0,
                isEgregious = true,
            )
            priceFactory.create(
                session = session,
                productOptionToken = productOptionTokens[1],
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = nonEgregiousReferenceMsrp,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "non-egregious",
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = 1.0,
                isEgregious = false,
            )
        }

        val response = brandUserTester.listMispricingIssues(
            egregiousFilter = EgregiousFilter.BOTH,
        )

        assertThat(response.productsWithMispricingIssues.map { it.token })
            .containsExactly(egregiousProduct.token, nonEgregiousProduct.token)
        val optionIssues = response.productsWithMispricingIssues.first()
            .productOptionsWithMispricingIssue.map { it.mispricingIssue!! }
        assertThat(optionIssues).hasSize(2)
        with(optionIssues[0]) {
            assertThat(isEgregious).isTrue()
            assertThat(referenceMsrp).isEqualTo(egregiousReferenceMsrp)
        }
        with(optionIssues[1]) {
            assertThat(isEgregious).isFalse()
            assertThat(referenceMsrp).isEqualTo(nonEgregiousReferenceMsrp)
        }
    }

    @Test
    fun `V2 orders by status bucket, then egregious, then ranking score`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)

        // Lower-priority statuses carry far higher ranking scores than the pending issues to prove
        // the status bucket dominates: egregious appealed/resolved/rejected must NOT outrank pending.
        val pendingEgregious = createProductWithStatusAndEgregious(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            rankingScore = 1.0,
        )
        val pendingNonEgregiousHigh = createProductWithStatusAndEgregious(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = false,
            rankingScore = 50.0,
        )
        val pendingNonEgregiousLow = createProductWithStatusAndEgregious(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = false,
            rankingScore = 5.0,
        )
        val appealedEgregious = createProductWithStatusAndEgregious(
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            rankingScore = 100.0,
        )
        val resolvedEgregious = createProductWithStatusAndEgregious(
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            isEgregious = true,
            rankingScore = 100.0,
        )
        val rejectedNonEgregious = createProductWithStatusAndEgregious(
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
            isEgregious = false,
            rankingScore = 100.0,
        )

        val response = brandUserTester.listMispricingIssues(
            pageSize = 50,
            statuses = listOf(
                MispricingIssue.MispricingIssueStatus.PENDING,
                MispricingIssue.MispricingIssueStatus.APPEALED,
                MispricingIssue.MispricingIssueStatus.RESOLVED,
                MispricingIssue.MispricingIssueStatus.REJECTED,
            ),
        )

        assertThat(response.productsWithMispricingIssues.map { it.token }).containsExactly(
            pendingEgregious.token,
            pendingNonEgregiousHigh.token,
            pendingNonEgregiousLow.token,
            appealedEgregious.token,
            resolvedEgregious.token,
            rejectedNonEgregious.token,
        )
    }

    @Test
    fun `does not return pricing issues captured more than 30 days ago`() {
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(31),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
        }

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues).isEmpty()
        assertThat(response.paginationData!!.totalResults).isEqualTo(0L)
    }

    @Test
    fun `issueType filter isolates overpriced and underpriced surfaces with zero cross-leakage`() {
        val overpricedProduct = createProductWithIssueType(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
        val underpricedProduct = createProductWithIssueType(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)

        val underpricedResponse = brandUserTester.listMispricingIssues(issueType = IssueType.UNDERPRICED)
        assertThat(underpricedResponse.productsWithMispricingIssues.map { it.token })
            .containsExactly(underpricedProduct.token)

        val overpricedResponse = brandUserTester.listMispricingIssues(issueType = IssueType.OVERPRICED)
        assertThat(overpricedResponse.productsWithMispricingIssues.map { it.token })
            .containsExactly(overpricedProduct.token)
    }

    @Test
    fun `omitting issueType defaults to the overpriced surface`() {
        val overpricedProduct = createProductWithIssueType(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
        createProductWithIssueType(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues.map { it.token })
            .containsExactly(overpricedProduct.token)
    }

    private fun createProductWithIssueType(
        issueType: ProductUniverseProductOptionPriceIssueType,
    ): Product {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = product.options.single().token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                issueType = issueType,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
        }
        return product
    }

    private fun createProductWithPricingIssue(
        capturedAt: DateTime,
        isEgregious: Boolean?,
        rankingScore: Double? = null,
    ): Product {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            productOptionTokens = listOf(product.options.single().token!!.toToken()),
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            rankingScore = rankingScore,
            isEgregious = isEgregious,
        )
        return product
    }

    private fun createProductWithStatusAndEgregious(
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean?,
        rankingScore: Double,
    ): Product {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            productOptionTokens = listOf(product.options.single().token!!.toToken()),
            capturedAt = clock.currentDateTime(),
            status = status,
            rankingScore = rankingScore,
            isEgregious = isEgregious,
        )
        return product
    }

    @Test
    fun `V2 includes Amazon-sourced issues`() {
        val multiOptionProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addVariations("Size", "S", "M")
            .build(brand)
        val productToken = multiOptionProduct.token!!.toToken<PRODUCT>()
        val optionTokens = multiOptionProduct.options.sortedBy { it.token }
        val brandWebsiteOptionToken = optionTokens[0].token!!.toToken<PRODUCT_OPTION>()
        val amazonOptionToken = optionTokens[1].token!!.toToken<PRODUCT_OPTION>()

        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = productToken,
            productOptionTokens = listOf(brandWebsiteOptionToken),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = productToken,
            productOptionTokens = listOf(amazonOptionToken),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )

        val response = brandUserTester.listMispricingIssues()

        assertThat(response.productsWithMispricingIssues).hasSize(1)
        val issueSources = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue
            .map { it.mispricingIssue!!.source }
        assertThat(issueSources).containsExactlyInAnyOrder(
            MispricingIssueSource.BRAND_WEBSITE,
            MispricingIssueSource.AMAZON,
        )
    }

    private fun createPendingIssue(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION> = product.options.single().token!!.toToken(),
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
        }
    }

    private fun seedFrenchTranslations(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for ((stringId, sourceText) in extractor.extract(dbProduct)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = "$DYNAMO_PREFIX$sourceText",
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.FRENCH,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
    }

    private fun seedFrenchVariationTranslations(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val entities = dbProduct.variationMap.entries.flatMap { entry ->
                listOf<DynamoLocalizable>(entry) + entry.valueEntries
            }
            for (entity in entities) {
                for ((stringId, sourceText) in extractor.extract(entity)) {
                    localizationDataWriter.createOrUpdateTranslation(
                        stringId = stringId,
                        sourceText = sourceText,
                        sourceLocale = LocaleKey.ENGLISH,
                        translation = Translation(
                            text = "$DYNAMO_PREFIX$sourceText",
                            source = TranslationSource.FAKE,
                            locale = LocaleKey.FRENCH,
                            state = State.TRANSLATED,
                            createdAt = clock.currentInstant(),
                            updatedAt = clock.currentInstant(),
                        ),
                    )
                }
            }
        }
    }
}

private const val EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE = 10L
private const val DYNAMO_PREFIX = "dynamo:"
