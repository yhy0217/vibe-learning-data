@file:Suppress("NoDependencyInjectionInUnitTests")

package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.listMispricingIssues
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class ReviewedPricingIssuesBackfillTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var scenario: BrandWithProductTestScenario
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        brandUserTester = scenario.brandUser
    }

    @Test
    fun `valid transitions REVIEW_REQUIRED row to PENDING`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:ac1"

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = scenario.brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = canonicalCrawl,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            )
        }

        val csv = "${productOptionToken.id},$canonicalCrawl,valid"
        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<ReviewedPricingIssuesBackfill>()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice =
                findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbProductUniverseProductOptionPrice!!.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `invalid transitions to INVALID and price-issues API does not return the row`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:ac2"

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = scenario.brand.token,
                referenceMsrp = FaireMoney(amountCents = 2000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = canonicalCrawl,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            )
        }

        val csv = "${productOptionToken.id},$canonicalCrawl,invalid"
        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<ReviewedPricingIssuesBackfill>()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice =
                findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbProductUniverseProductOptionPrice!!.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        }

        val response = brandUserTester.listMispricingIssues()
        assertThat(response.productsWithMispricingIssues).isEmpty()
    }

    @Test
    fun `unmatched row is skipped and other rows still process`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val matchedCanonical = "cc:ac3a"

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = scenario.brand.token,
                referenceMsrp = FaireMoney(amountCents = 3000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = matchedCanonical,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            )
        }

        val orphanToken = "po:does_not_exist_in_db"
        val csv = """
            $orphanToken,cc:orphan,valid
            ${productOptionToken.id},$matchedCanonical,valid
        """.trimIndent()

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<ReviewedPricingIssuesBackfill>()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice =
                findByProductOptionAndCanonical(session, productOptionToken, matchedCanonical)
            assertThat(dbProductUniverseProductOptionPrice!!.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `idempotent second run does not change already transitioned row`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:ac4"

        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = scenario.brand.token,
                referenceMsrp = FaireMoney(amountCents = 4000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = canonicalCrawl,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            )
        }

        val csv = "${productOptionToken.id},$canonicalCrawl,valid"
        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<ReviewedPricingIssuesBackfill>()
            backfila.runBackfill<ReviewedPricingIssuesBackfill>()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice =
                findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbProductUniverseProductOptionPrice!!.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    private fun uploadCsv(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = ReviewedPricingIssuesBackfill.REVIEWED_PRICING_ISSUES_BACKFILL_CSV,
            content = content,
        )
    }

    private fun findByProductOptionAndCanonical(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        canonicalCrawlToken: String,
    ): DbCatalogProductUniverseProductOptionPrice? {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { table ->
            addEq(table.productOptionToken, productOptionToken)
            addEq(table.canonicalCrawlToken, canonicalCrawlToken)
        }.uniqueResult()
    }
}
