package com.faire.layout.discover_page

import com.faire.brand.reviews.BrandReviewSummaryEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.settings.ThreeVariantXP
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys
import com.faire.seo.support.CoreSeoSettings
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_QUERY = "test-query-top-reviewed"

/**
 * Walks the variant × eligibility matrix for the top-reviewed-brand recommender.
 *
 * Mutual exclusion with [DiscoverPageRelatedBrandSearchRecommender] is asserted in the
 * companion test for that recommender; here we focus on the variant logic and on the
 * hero-banner coordination via [DiscoverPageHeroBannerRecommender.finalAdjustment].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageTopReviewedBrandRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var taskRunner: TestTaskRunner

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        // The related-brand carousel is the baseline behavior for logged-out visitors; the tests
        // below exercise the top-reviewed-brand variants layered on top of it.
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `top-reviewed-brand carousel is not shown in CONTROL`() {
        setVariant(ThreeVariantXP.Bucket.CONTROL)
        val brand = createBrandWithReviewSummary(productCount = 5, reviewCount = 50, rating = 4.8f)
        publishProductsForQuery(brand = brand, productCount = 5)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        assertThat(discoverPage.topReviewedBrandCarousel()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `top-reviewed-brand carousel renders alongside hero in VARIANT_2`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_2)
        val brand = createBrandWithReviewSummary(productCount = 5, reviewCount = 50, rating = 4.8f)
        publishProductsForQuery(brand = brand, productCount = 5)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        val carousel = discoverPage.topReviewedBrandCarousel()
        assertThat(carousel).isNotNull()
        assertThat(carousel!!.onClickEventName)
            .isEqualTo(OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL)
        assertThat(carousel.brandsByToken).containsKey(brand.id)
        assertThat(carousel.layoutElementData).hasSize(5)

        // Hero is preserved in both VARIANT_2 and VARIANT_3 — the FE decides condensed
        // (VARIANT_2) vs. regular (VARIANT_3) rendering based on the variant assignment plus
        // the carousel's presence in the response.
        assertThat(discoverPage.heroBanner()).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `top-reviewed-brand carousel renders alongside hero in VARIANT_3`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_3)
        val brand = createBrandWithReviewSummary(productCount = 5, reviewCount = 50, rating = 4.8f)
        publishProductsForQuery(brand = brand, productCount = 5)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        val carousel = discoverPage.topReviewedBrandCarousel()
        assertThat(carousel).isNotNull()
        assertThat(carousel!!.onClickEventName)
            .isEqualTo(OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL)
        assertThat(carousel.brandsByToken).containsKey(brand.id)
        assertThat(discoverPage.heroBanner()).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `falls back to control behavior in VARIANT_2 when no eligible brand`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_2)
        // Brand has only 3 reviews — below minReviewCount=10. Renders ineligible.
        val brand = createBrandWithReviewSummary(productCount = 5, reviewCount = 3, rating = 5.0f)
        publishProductsForQuery(brand = brand, productCount = 5)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        assertThat(discoverPage.topReviewedBrandCarousel()).isNull()
        // No PRODUCT_TILE_GRID emitted ⇒ finalAdjustment does not drop the hero ⇒ user sees
        // the same content as CONTROL. This guarantees VARIANT_2 + ineligible never degrades
        // worse than CONTROL.
        assertThat(discoverPage.heroBanner()).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `falls back to control behavior in VARIANT_3 when no eligible brand`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_3)
        val brand = createBrandWithReviewSummary(productCount = 5, reviewCount = 3, rating = 5.0f)
        publishProductsForQuery(brand = brand, productCount = 5)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        assertThat(discoverPage.topReviewedBrandCarousel()).isNull()
        assertThat(discoverPage.heroBanner()).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not render when query is missing`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_3)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest())

        assertThat(discoverPage.topReviewedBrandCarousel()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not render or search when brandToken is set`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_3)
        val brand = createBrandWithReviewSummary(productCount = 5, reviewCount = 50, rating = 4.8f)
        publishProductsForQuery(brand = brand, productCount = 5)

        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(query = TEST_QUERY, brandToken = brand.id),
        )

        assertThat(discoverPage.topReviewedBrandCarousel()).isNull()
        assertThat(searchServiceClient.getAllPreviousSearchProductsRequests())
            .noneMatch { request ->
                val filterKeys = request.queryProductsRequest?.filterKeys.orEmpty()
                filterKeys.isEmpty() || filterKeys.contains(SearchFilterKeys.BRAND_KEY_PREFIX + brand.id)
            }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mutual exclusion - does not render when related brand is found`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_3)
        val relatedBrand = testSetupHelper.createBrand()
        val relatedBrandProducts = List(5) {
            testSetupHelper.createProductForBrand(brandToken = relatedBrand.token)
        }
        searchServiceClient.overrideProductsForQuery(
            query = TEST_QUERY,
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = relatedBrand.token,
            brandSearchProducts = relatedBrandProducts.map { product ->
                TestSearchServiceClient.TestQueryProduct(
                    token = product.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        // Related-brand carousel renders (uses DISCOVER_PAGE_BRAND_CAROUSEL); top-reviewed-brand
        // does not. Mutual exclusion holds.
        val brandRelatedCarousel = discoverPage.layoutElements.firstOrNull { element ->
            element.type == LayoutElement.Type.PRODUCT_TILE_GRID &&
                element.onClickEventName == OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL
        }
        assertThat(brandRelatedCarousel).isNotNull()
        assertThat(discoverPage.topReviewedBrandCarousel()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `caps brand carousel at 12 products`() {
        setVariant(ThreeVariantXP.Bucket.VARIANT_2)
        val brand = createBrandWithReviewSummary(productCount = 15, reviewCount = 50, rating = 4.8f)
        publishProductsForQuery(brand = brand, productCount = 15)

        val discoverPage = anonymousUserTester.getDiscoverPage(DiscoverPageLayoutRequest(query = TEST_QUERY))

        val carousel = discoverPage.topReviewedBrandCarousel()
        assertThat(carousel).isNotNull()
        assertThat(carousel!!.layoutElementData).hasSize(12)
    }

    private fun setVariant(variant: ThreeVariantXP.Bucket) {
        settingsMutator.writeSingleValue(
            CoreSeoSettings.DISCOVER_PAGE_TOP_REVIEWED_BRAND_052526,
            variant,
        )
    }

    private fun createBrandWithReviewSummary(
        productCount: Int,
        reviewCount: Long,
        rating: Float,
    ): Token<BRAND> {
        val brand = testSetupHelper.createBrand()
        repeat(productCount) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(
                brandToken = brand.token,
                overallRating = rating,
                totalReviews = reviewCount,
                version = 0,
            ),
        )
        return brand.token
    }

    private fun publishProductsForQuery(brand: Token<BRAND>, productCount: Int) {
        // Search returns products for the query; no suggestedBrandToken (i.e., the related-brand
        // recommender will not render).
        val products = (0 until productCount).map { idx ->
            TestSearchServiceClient.TestQueryProduct(
                token = testSetupHelper.createProductForBrand(brandToken = brand).token,
                impressionId = "imp-$idx-${impressionsRecorder.generateImpressionId()}",
            )
        }
        // Page-1 unfiltered search: used for candidate selection + mutual-exclusion check.
        searchServiceClient.overrideProductsForQuery(
            query = TEST_QUERY,
            filterKeys = listOf(),
            productTokens = products.map { it.token!! },
            productImpressionIds = products.map { it.impressionId!! },
            suggestedBrandToken = null,
        )
        // Brand-filtered follow-up: used to fill the carousel after the top brand is picked.
        searchServiceClient.overrideProductsForQuery(
            query = TEST_QUERY,
            filterKeys = listOf("brand:${brand.id}"),
            productTokens = products.map { it.token!! },
            productImpressionIds = products.map { it.impressionId!! },
            suggestedBrandToken = null,
        )
    }

    private fun DiscoverPageLayoutResponse.topReviewedBrandCarousel(): LayoutElement? {
        return layoutElements.firstOrNull { element ->
            element.type == LayoutElement.Type.PRODUCT_TILE_GRID &&
                element.onClickEventName == OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL
        }
    }

    private fun DiscoverPageLayoutResponse.heroBanner(): LayoutElement? {
        return layoutElements.firstOrNull { element ->
            element.type == LayoutElement.Type.MARKETING_BANNER &&
                element.placement == LayoutElement.Placement.ABOVE_TITLE
        }
    }
}
