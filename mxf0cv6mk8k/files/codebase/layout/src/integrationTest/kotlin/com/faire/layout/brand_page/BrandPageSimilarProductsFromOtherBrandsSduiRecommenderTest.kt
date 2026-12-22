package com.faire.layout.brand_page

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.OnClickEventNames.LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselProductTokens
import com.faire.layout.getComponentByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.search.TestSearchServiceClient
import com.faire.seo.schema.FeaturedProductTokenDataCRUDService
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.logging.ProductSurfaceContainer.LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL as LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER

private const val BRAND_PAGE_IMPRESSION_BASE_PATH = "/brand-page-carousels"
private const val SIMILAR_PRODUCTS_IMPRESSION_PATH =
    "$BRAND_PAGE_IMPRESSION_BASE_PATH/$LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
@MiskTest(startService = true)
internal class BrandPageSimilarProductsFromOtherBrandsSduiRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var featuredProductTokenDataCRUDService: FeaturedProductTokenDataCRUDService

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var brandToken: Token<BRAND>
    private lateinit var featuredProductTokens: List<Token<PRODUCT>>
    private lateinit var recommendedProductTokens: List<Token<PRODUCT>>
    private lateinit var loggedOutUser: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(featuredProductTokenDataCRUDService)

        brandToken = testSetupHelper.createBrand().token
        featuredProductTokens = List(3) { testSetupHelper.createProductForBrand(brandToken).token }
        recommendedProductTokens = List(8) { index ->
            val otherBrand = testSetupHelper.createBrand(basedInCountry = Country.USA, name = "Other Brand $index")
            testSetupHelper.createProductForBrand(
                brandToken = otherBrand.token,
                name = "Recommended Product $index",
            ).token
        }
        loggedOutUser = anonymousUserTesterFactory.create()

        featuredProductTokenDataCRUDService.setFeaturedProductTokens(
            mapOf(brandToken to featuredProductTokens),
        )
        searchServiceClient.addVisualSimilarRecommendedProducts(recommendedProductTokens)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged-out brand page SDUI includes similar products from other brands`() {
        val carousel = loggedOutUser
            .getBrandPageSDUIComponents(brandToken)
            .getComponentByName(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL)!!
            .carouselComponent!!

        assertThat(carousel.title?.text).isEqualTo("Similar products")
        assertThat(carousel.tiles).hasSize(recommendedProductTokens.size)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged-in brand page SDUI omits similar products from other brands`() {
        val retailer = retailerUserTesterFactory.create()

        assertThat(
            retailer.getBrandPageSDUIComponents(brandToken)
                .getComponentByName(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL),
        ).isNull()
        assertThat(impressionTester.getProductImpressions()).noneMatch { it.path == SIMILAR_PRODUCTS_IMPRESSION_PATH }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `records product impressions and an impression request for similar products`() {
        val viewLayout = loggedOutUser.getBrandPageSDUIComponents(brandToken)
        val requestId = viewLayout.loggingData!!.requestId
        val carousel = viewLayout.getComponentByName(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL)!!

        assertThat(
            carousel.loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer,
        ).isEqualTo(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER)

        val carouselComponent = carousel.carouselComponent!!
        val layoutImpressionIds = carouselComponent.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.impressionId
                ?: tile.productTile?.product?.product?.impressionId
        }
        with(layoutImpressionIds) {
            assertThat(this).hasSameSizeAs(carouselComponent.tiles)
            assertThat(this).allMatch { it.isNotBlank() }
            assertThat(this).doesNotHaveDuplicates()
        }

        val expectedTokens = carousel.carouselProductTokens()
        with(impressionTester.getProductImpressions().filter { it.path == SIMILAR_PRODUCTS_IMPRESSION_PATH }) {
            assertThat(map { it.productToken }).containsExactlyInAnyOrderElementsOf(expectedTokens)
            assertThat(map { it.impressionId }).containsExactlyInAnyOrderElementsOf(layoutImpressionIds)
            assertThat(this).allSatisfy { impression ->
                assertThat(impression.impressionId).isNotNull()
                assertThat(impression.requestId).isEqualTo(requestId)
                assertThat(impression.productSurfaceContainer)
                    .isEqualTo(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER)
                assertThat(impression.promotedBy).isEmpty()
            }
        }

        with(impressionTester.getImpressionRequests().filter { it.path == BRAND_PAGE_IMPRESSION_BASE_PATH }) {
            assertThat(this).hasSize(1)
            assertThat(single().requestId).isEqualTo(requestId)
            assertThat(single().productSurfaceContainers)
                .contains(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER.name)
        }
    }
}
