package com.faire.catalogs.taxonomy

import app.cash.backfila.embedded.Backfila
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.catalogs.taxonomy.backfill.BackfillTaxonomyTypeLlavaPredictionJobs
import com.faire.catalogs.taxonomy.backfill.BackfillTaxonomyTypeLlavaPredictionJobs.Companion.BRAND_TOKEN_STRING
import com.faire.catalogs.taxonomy.backfill.BackfillTaxonomyTypeLlavaPredictionJobs.Companion.CUTOFF_DATE_END_STRING
import com.faire.catalogs.taxonomy.backfill.BackfillTaxonomyTypeLlavaPredictionJobs.Companion.CUTOFF_DATE_START_STRING
import com.faire.catalogs.taxonomy.backfill.BackfillTaxonomyTypeLlavaPredictionJobs.Companion.PURCHASABLE_ONLY_STRING
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogLevel.INFO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString
import okio.ByteString.Companion.encode
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INVALID_BRAND_TOKEN = "not-a-brand"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class BackfillTaxonomyTypeLlavaPredictionJobsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var taxonomyType: TaxonomyType

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

        taxonomyType = adminUser.createTaxonomyType("Test Taxonomy Type")
    }

    @Test
    @RunJobs
    fun `backfill processes published products without taxonomy type updated after cutoff date`() {
        val eligibleProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)

        // Use a cutoff date before the current time so the product is eligible
        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).hasSize(1)

        val job = publishedJobs.single()
        assertThat(job.productToken).isEqualTo(eligibleProductToken)
        assertThat(job.source.createdBy).isEqualTo(Product.CreatedBy.FAIRE)
        assertThat(job.source.createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)
        assertThat(job.source.createdByUserToken).isNull()
        assertThat(job.overrideExistingTaxonomyType).isTrue()
    }

    @Test
    @RunJobs
    fun `backfill skips products with existing taxonomy type`() {
        productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setTaxonomyType(taxonomyType)
            .build(brand)

        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    @RunJobs
    fun `backfill skips unpublished products`() {
        createProductWithNullTaxonomyType(brand, Product.LifecycleState.DRAFT)
        createProductWithNullTaxonomyType(brand, Product.LifecycleState.UNPUBLISHED)
        createProductWithNullTaxonomyType(brand, Product.LifecycleState.SOFT_DELETED)

        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    @RunJobs
    fun `backfill processes multiple eligible products`() {
        val product1Token = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        val product2Token = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        val product3Token = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)

        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).hasSize(3)
        assertThat(publishedJobs).extracting<Token<PRODUCT>> { it.productToken }.containsExactlyInAnyOrder(
            product1Token,
            product2Token,
            product3Token,
        )
    }

    @Test
    @RunJobs
    fun `backfill filters correctly with mixed product states`() {
        // Eligible: PUBLISHED, no taxonomy, updated after cutoff
        val eligibleProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)

        // Ineligible: PUBLISHED but has taxonomy
        productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setTaxonomyType(taxonomyType)
            .build(brand)

        // Ineligible: no taxonomy but DRAFT
        createProductWithNullTaxonomyType(brand, Product.LifecycleState.DRAFT)

        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().productToken).isEqualTo(eligibleProductToken)
    }

    @Test
    @WithLogLevel(INFO)
    fun `dry run mode logs without publishing jobs`() {
        val eligibleProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)

        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = true,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        // No jobs should be published in dry run
        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).isEmpty()

        // Should log the dry run message
        assertThat(TestInfoAppender.takeLastMessageContaining("Dry run mode"))
            .contains("would have published job")
            .contains(eligibleProductToken.id)
    }

    @Test
    @RunJobs
    fun `backfill processes products across multiple brands`() {
        val brand2 = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(brand2)

        val product1Token = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        val product2Token = createProductWithNullTaxonomyType(brand2, Product.LifecycleState.PUBLISHED)

        val cutoffDate = clock.currentDateTime().minusDays(1).toString()

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to cutoffDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(publishedJobs).hasSize(2)

        assertThat(publishedJobs).extracting<Token<PRODUCT>> { it.productToken }.containsExactlyInAnyOrder(
            product1Token,
            product2Token,
        )
    }

    @Test
    @RunJobs
    fun `backfill respects date range when cutoffDateEnd is provided`() {
        val currentTime = clock.currentDateTime()
        val startDate = currentTime.minusDays(2).toString()
        val endDate = currentTime.minusDays(1).toString()

        // This product should be in range (created now, which is after the range)
        createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                CUTOFF_DATE_START_STRING to startDate.encode(),
                CUTOFF_DATE_END_STRING to endDate.encode(),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        // Product created now should not be in the past date range
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    @RunJobs
    fun `backfill with empty date range processes no products`() {
        createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)

        val currentTime = clock.currentDateTime()
        // Set a date range where start > end (invalid range)
        val startDate = currentTime.plusDays(1).toString()
        val endDate = currentTime.minusDays(1).toString()

        assertThatThrownBy {
            backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
                dryRun = false,
                parameters = mapOf(
                    CUTOFF_DATE_START_STRING to startDate.encode(),
                    CUTOFF_DATE_END_STRING to endDate.encode(),
                ),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("cutoffDateStart")
            .hasMessageContaining("must be before cutoffDateEnd")
    }

    @Test
    fun `backfill skips products on inactive brands by default`() {
        val activeBrandProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        createProductWithNullTaxonomyType(inactiveBrand(), Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(cutoffDateStartParam()),
        )

        assertPublishedJobTokens(activeBrandProductToken)
    }

    @Test
    fun `backfill skips products that are not for sale by default`() {
        val forSaleProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        val salesPausedProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        pauseSales(salesPausedProductToken)

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(cutoffDateStartParam()),
        )

        assertPublishedJobTokens(forSaleProductToken)
    }

    @Test
    fun `backfill includes products on inactive brands when purchasableOnly is false`() {
        val activeBrandProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        val inactiveBrandProductToken = createProductWithNullTaxonomyType(
            inactiveBrand(),
            Product.LifecycleState.PUBLISHED,
        )

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                cutoffDateStartParam(),
                PURCHASABLE_ONLY_STRING to "false".encode(),
            ),
        )

        assertPublishedJobTokens(activeBrandProductToken, inactiveBrandProductToken)
    }

    @Test
    fun `backfill canaries a single brand when brandToken is set`() {
        val otherBrand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(otherBrand)
        val canaryProductToken = createProductWithNullTaxonomyType(brand, Product.LifecycleState.PUBLISHED)
        createProductWithNullTaxonomyType(otherBrand, Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
            dryRun = false,
            parameters = mapOf(
                cutoffDateStartParam(),
                BRAND_TOKEN_STRING to brand.token.id.encode(),
            ),
        )

        assertPublishedJobTokens(canaryProductToken)
    }

    @Test
    fun `backfill rejects an invalid brandToken`() {
        assertThatThrownBy {
            backfila.runBackfill<BackfillTaxonomyTypeLlavaPredictionJobs>(
                dryRun = false,
                parameters = mapOf(
                    cutoffDateStartParam(),
                    BRAND_TOKEN_STRING to INVALID_BRAND_TOKEN.encode(),
                ),
            )
        }.isIllegalArgumentException("Invalid brandToken: $INVALID_BRAND_TOKEN")
    }

    private fun cutoffDateStartParam(): Pair<String, ByteString> =
        CUTOFF_DATE_START_STRING to clock.currentDateTime().minusDays(1).toString().encode()

    private fun pauseSales(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.states.publishWithSalesPaused()
            session.update(dbProduct)
        }
    }

    private fun assertPublishedJobTokens(vararg expectedProductTokens: Token<PRODUCT>) {
        assertThat(jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>())
            .extracting<Token<PRODUCT>> { it.productToken }
            .containsExactlyInAnyOrder(*expectedProductTokens)
    }

    private fun inactiveBrand(): BrandEvent {
        val inactiveBrand = brandBuilderProvider.get().setActive(false).build()
        brandUserTesterFactory.signUp(inactiveBrand)
        return inactiveBrand
    }

    private fun createProductWithNullTaxonomyType(
        brand: BrandEvent,
        lifeCycleState: Product.LifecycleState,
    ): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .setLifecycleState(lifeCycleState)
            .build(brand)
        setProductNullTaxonomyType(product.token!!.toToken())

        return product.token!!.toToken()
    }

    private fun setProductNullTaxonomyType(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.taxonomyType = null
            session.update(dbProduct)
        }
    }
}
