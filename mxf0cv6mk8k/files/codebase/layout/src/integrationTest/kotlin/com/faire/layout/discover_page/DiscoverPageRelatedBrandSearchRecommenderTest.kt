package com.faire.layout.discover_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.useragent.UserAgent
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutServiceSetting.HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SearchProductsRpcSduiRequest
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_QUERY = "test-query"
@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class DiscoverPageRelatedBrandSearchRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var taskRunner: TestTaskRunner

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var adminUserTester: AdminUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        adminUserTester = adminUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is not shown for robots`() {
        val discoverPage = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getDiscoverPage(
                DiscoverPageLayoutRequest(query = TEST_QUERY),
            )
        }

        assertThat(discoverPage.layoutElements.firstOrNull { it.type == LayoutElement.Type.PRODUCT_TILE_GRID })
            .isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is shown for admin when related brand is found`() {
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })

        val carousel = adminUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(query = TEST_QUERY),
        ).layoutElements.first { element ->
            element.type == LayoutElement.Type.PRODUCT_TILE_GRID &&
                element.onClickEventName == OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL
        }

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is not shown when no query is provided`() {
        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(),
        )

        assertThat(discoverPage.layoutElements.firstOrNull { it.type == LayoutElement.Type.PRODUCT_TILE_GRID })
            .isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is not shown when no related brand is found`() {
        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(query = TEST_QUERY),
        )

        assertThat(discoverPage.layoutElements.firstOrNull { it.type == LayoutElement.Type.PRODUCT_TILE_GRID })
            .isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is not shown when related brand is found but has no products`() {
        val brand = testSetupHelper.createBrand()

        searchServiceClient.overrideSearchBrandsProductAwareSuggestedBrand(
            query = TEST_QUERY,
            suggestedBrandToken = brand.token,
            brandRelatedProducts = listOf(),
        )

        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(query = TEST_QUERY),
        )

        assertThat(discoverPage.layoutElements.firstOrNull { it.type == LayoutElement.Type.PRODUCT_TILE_GRID })
            .isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel shows products when related brand is found`() {
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })

        val carousel = getBrandCarousel(TEST_QUERY)

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
        assertThat(unfilteredSearchRequests()).isNotEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel uses brand products when brandToken is set`() {
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )

        val carousel = getBrandCarousel(query = TEST_QUERY, brandToken = brand.token.id)

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
        assertThat(searchServiceClient.getAllPreviousSearchProductsRequests())
            .noneMatch { request ->
                request.queryProductsRequest?.filterKeys?.contains(
                    SearchFilterKeys.BRAND_KEY_PREFIX + brand.token.id,
                ) == true
            }
        with(searchServiceClient.getPreviousSearchBrandProductsRequest()!!) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(paginationData!!.pageSize).isEqualTo(11L)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel uses brand products when only brandToken is set`() {
        val brand = testSetupHelper.createBrand(name = "Acme Candles")
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )

        val carousel = getBrandCarousel(query = null, brandToken = brand.token.id)

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
        assertThat(unfilteredSearchRequests()).isEmpty()
        with(searchServiceClient.getPreviousSearchBrandProductsRequest()!!) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(paginationData!!.pageSize).isEqualTo(11L)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel only shows up to 11 products when a related brand with products is found`() {
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(15) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })

        val carousel = getBrandCarousel(TEST_QUERY)

        carousel.assertBrandCarousel(
            expectedProductCount = 11,
            expectedBrandToken = brand.token,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel includes brand info`() {
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })

        val carousel = getBrandCarousel(TEST_QUERY)

        assertThat(carousel.brandsByToken).containsKey(brand.token.id)
        assertThat(carousel.brandsByToken[brand.token.id]?.token).isEqualTo(brand.token.id)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is shown when featured product is from the same brand`() {
        settingsMutator.writeSingleValue(HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207, true)
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })

        val carousel = getBrandCarousel(
            query = TEST_QUERY,
            featuredProductToken = brandProducts.first().token.id,
        )

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is replaced by hero banner in treatment when featured product is from another brand`() {
        settingsMutator.writeSingleValue(HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207, true)
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })
        val otherBrand = testSetupHelper.createBrand()
        val otherBrandProduct = testSetupHelper.createProductForBrand(brandToken = otherBrand.token)

        val discoverPage = anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(query = TEST_QUERY, featuredProductToken = otherBrandProduct.token.id),
        )

        assertThat(discoverPage.layoutElements)
            .noneMatch { it.onClickEventName == OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL }
        assertThat(discoverPage.layoutElements)
            .anyMatch { it.onClickEventName == OnClickEventNames.DISCOVER_PAGE_HERO_BANNER }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is shown in control when featured product is from another brand`() {
        settingsMutator.writeSingleValue(HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207, false)
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })
        val otherBrand = testSetupHelper.createBrand()
        val otherBrandProduct = testSetupHelper.createProductForBrand(brandToken = otherBrand.token)

        val carousel = getBrandCarousel(
            query = TEST_QUERY,
            featuredProductToken = otherBrandProduct.token.id,
        )

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is shown when featured product does not exist`() {
        settingsMutator.writeSingleValue(HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207, true)
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        stubRelatedBrandSearchResults(brand.token, brandProducts.map { it.token })

        val carousel = getBrandCarousel(
            query = TEST_QUERY,
            featuredProductToken = Token.generate<PRODUCT>().id,
        )

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand carousel is shown for brandToken requests even when featured product is from another brand`() {
        settingsMutator.writeSingleValue(HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207, true)
        val brand = testSetupHelper.createBrand()
        val brandProducts = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )
        val otherBrand = testSetupHelper.createBrand()
        val otherBrandProduct = testSetupHelper.createProductForBrand(brandToken = otherBrand.token)

        val carousel = getBrandCarousel(
            query = TEST_QUERY,
            brandToken = brand.token.id,
            featuredProductToken = otherBrandProduct.token.id,
        )

        carousel.assertBrandCarousel(
            expectedProductCount = 5,
            expectedBrandToken = brand.token,
        )
    }

    private fun stubRelatedBrandSearchResults(
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    ) {
        searchServiceClient.overrideProductsForQuery(
            query = TEST_QUERY,
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = brandToken,
            brandSearchProducts = productTokens.map { token ->
                TestSearchServiceClient.TestQueryProduct(
                    token = token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )
    }

    private fun getBrandCarousel(
        query: String?,
        brandToken: String? = null,
        featuredProductToken: String? = null,
    ): LayoutElement {
        return anonymousUserTester.getDiscoverPage(
            DiscoverPageLayoutRequest(
                query = query,
                brandToken = brandToken,
                featuredProductToken = featuredProductToken,
            ),
        ).layoutElements.first { element ->
            element.type == LayoutElement.Type.PRODUCT_TILE_GRID &&
                element.onClickEventName == OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL
        }
    }

    private fun unfilteredSearchRequests(): List<SearchProductsRpcSduiRequest> {
        return searchServiceClient.getAllPreviousSearchProductsRequests()
            .filter { it.queryProductsRequest?.filterKeys?.isEmpty() == true }
    }

    private fun LayoutElement.assertBrandCarousel(
        expectedProductCount: Int,
        expectedBrandToken: Token<BRAND>,
    ) {
        assertThat(type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_GRID)
        assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
        assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)

        assertThat(layoutElementData).hasSize(expectedProductCount)
        assertThat(layoutElementData).allMatch { it.leanProductTile != null }
        assertThat(brandsByToken).containsKey(expectedBrandToken.id)
        assertThat(ctaText).isNotNull()
        assertThat(ctaText).isNotEmpty()
    }
}
