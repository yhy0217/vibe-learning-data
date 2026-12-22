package com.faire.catalogs.taxonomy

import app.cash.backfila.embedded.Backfila
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.runBackfill
import com.faire.brand.createBrand
import com.faire.brand.createShopPreferences
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.taxonomy_predictor.jobs.BookAdultLlmFallbackJob
import com.faire.catalogs.taxonomy.backfill.BackfillBookAdultLlmFallbackJobs
import com.faire.catalogs.taxonomy.backfill.BackfillBookAdultLlmFallbackJobs.Params
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val INVALID_TAXONOMY_TYPE_TOKEN = "not-a-token"
private const val DEFAULT_SPREAD_HOURS = 480L
private val BOOKS_BY_SPLITSHOPS_BRAND_TOKEN = "b_4d6jvdz5w2".toToken<BRAND>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class BackfillBookAdultLlmFallbackJobsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var randoms: TestRandoms

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var otherBrand: BrandEvent
    private lateinit var bookAdult: TaxonomyType
    private lateinit var otherType: TaxonomyType

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        otherBrand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(brand)
        brandUserTesterFactory.signUp(otherBrand)
        val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        bookAdult = adminUser.createTaxonomyType("Book - Adult")
        otherType = adminUser.createTaxonomyType("Candles")
    }

    @Test
    fun `publishes jobs for published purchasable products with the configured taxonomy type`() {
        val eligibleToken = createProduct(brand, bookAdult, Product.LifecycleState.PUBLISHED)
        createProduct(brand, otherType, Product.LifecycleState.PUBLISHED)
        createProduct(brand, bookAdult, Product.LifecycleState.DRAFT)

        backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
            dryRun = false,
            params = Params(taxonomyTypeToken = bookAdult.token!!, publishSpreadHours = 0),
        )

        assertPublishedJobTokens(eligibleToken)
    }

    @Test
    fun `spreads publishes over the default window for a full run`() {
        val eligibleToken = createProduct(brand, bookAdult, Product.LifecycleState.PUBLISHED)
        val delaySeconds = Duration.ofHours(DEFAULT_SPREAD_HOURS).seconds - 1
        randoms.enqueueNextLongValues(delaySeconds)
        val runStartedAt = clock.currentDateTime()

        backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
            dryRun = false,
            params = Params(taxonomyTypeToken = bookAdult.token!!),
        )

        assertThat(jobPublisher.takePublishedJobs<BookAdultLlmFallbackJob>()).isEmpty()
        with(jobPublisher.getDelayedJobsByType<BookAdultLlmFallbackJob>().single()) {
            assertThat(job.productToken).isEqualTo(eligibleToken)
            assertThat(publishAt).isEqualTo(runStartedAt.plusSeconds(delaySeconds.toInt()))
        }
    }

    @Test
    fun `canaries a single brand when brandToken is set`() {
        val eligibleToken = createProduct(brand, bookAdult, Product.LifecycleState.PUBLISHED)
        createProduct(otherBrand, bookAdult, Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
            dryRun = false,
            params = Params(
                taxonomyTypeToken = bookAdult.token!!,
                brandToken = brand.token.id,
            ),
        )

        assertPublishedJobTokens(eligibleToken)
    }

    @Test
    fun `skips Books by splitShops on a full run`() {
        val splitShops = createBooksBySplitShopsBrand()
        val eligibleToken = createProduct(brand, bookAdult, Product.LifecycleState.PUBLISHED)
        createProduct(splitShops, bookAdult, Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
            dryRun = false,
            params = Params(taxonomyTypeToken = bookAdult.token!!, publishSpreadHours = 0),
        )

        assertPublishedJobTokens(eligibleToken)
    }

    @Test
    fun `runs Books by splitShops when brandToken targets it`() {
        val splitShops = createBooksBySplitShopsBrand()
        val splitShopsProductToken = createProduct(splitShops, bookAdult, Product.LifecycleState.PUBLISHED)
        createProduct(brand, bookAdult, Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
            dryRun = false,
            params = Params(
                taxonomyTypeToken = bookAdult.token!!,
                brandToken = splitShops.token.id,
            ),
        )

        assertPublishedJobTokens(splitShopsProductToken)
    }

    @Test
    fun `dry run does not publish jobs`() {
        createProduct(brand, bookAdult, Product.LifecycleState.PUBLISHED)

        backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
            dryRun = true,
            params = Params(taxonomyTypeToken = bookAdult.token!!),
        )

        assertThat(jobPublisher.takePublishedJobs<BookAdultLlmFallbackJob>()).isEmpty()
        assertThat(jobPublisher.getDelayedJobsByType<BookAdultLlmFallbackJob>()).isEmpty()
    }

    @Test
    fun `rejects a negative publish spread`() {
        assertThatThrownBy {
            backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
                dryRun = false,
                params = Params(taxonomyTypeToken = bookAdult.token!!, publishSpreadHours = -1),
            )
        }.isIllegalArgumentException("publishSpreadHours must not be negative: -1")
    }

    @Test
    fun `rejects an invalid taxonomy type token`() {
        assertThatThrownBy {
            backfila.runBackfill<BackfillBookAdultLlmFallbackJobs, Params>(
                dryRun = false,
                params = Params(taxonomyTypeToken = INVALID_TAXONOMY_TYPE_TOKEN),
            )
        }.isIllegalArgumentException("Invalid taxonomyTypeToken: $INVALID_TAXONOMY_TYPE_TOKEN")
    }

    private fun assertPublishedJobTokens(expectedProductToken: Token<PRODUCT>) {
        val publishedJobs = jobPublisher.takePublishedJobs<BookAdultLlmFallbackJob>()
        assertThat(publishedJobs).extracting<Token<PRODUCT>> { it.productToken }
            .containsExactly(expectedProductToken)
        assertThat(publishedJobs).extracting<Token<TAXONOMY_TYPE>> { it.expectedTaxonomyTypeToken }
            .containsOnly(bookAdult.token!!.toToken())
    }

    private fun createBooksBySplitShopsBrand(): BrandEvent {
        val splitShops = serviceEventFixture.createBrand(token = BOOKS_BY_SPLITSHOPS_BRAND_TOKEN)
        serviceEventFixture.createShopPreferences(splitShops.token)
        brandUserTesterFactory.signUp(splitShops)
        return splitShops
    }

    private fun createProduct(
        brand: BrandEvent,
        taxonomyType: TaxonomyType,
        lifecycleState: Product.LifecycleState,
    ): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .setLifecycleState(lifecycleState)
            .setTaxonomyType(taxonomyType)
            .build(brand)
        return product.token!!.toToken()
    }
}
