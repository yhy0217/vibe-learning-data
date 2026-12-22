package com.faire.layout.brand_page

import com.faire.brands.BrandEvent
import com.faire.brands.referrals.client.FakeReferralCandidateServingClient
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_LEAD_REFERRAL
import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.LayoutBrandPageSettings.IMMERSIVE_BRAND_TILE_BYML_XP_261124
import com.faire.layout.SimilarBrandsTestHelper
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.brand_page.BrandPageGridImpressionPath.FILTERED_COMPONENTS
import com.faire.layout.brand_page.BrandPageImmersiveBrandTilesBuilder.Companion.PRODUCTS_PER_TILE
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.Companion.MIN_BYML_SIMILAR_BRANDS
import com.faire.layout.brand_page.referral_tile.ReferralTileSourceType
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.brand.referral_candidates.ReferralCandidateRowContext
import com.faire.proto.brand.referral_candidates.ReferralCandidateViewWindow
import com.faire.proto.brand.referral_candidates.SelectTopReferralCandidateResponse
import com.faire.proto.brand.referral_candidates.ServedReferralCandidate
import com.faire.proto.data.BrandPageCategoryNavigationNode
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.GetBrandPageCategoryNavigationDataRequest
import com.faire.proto.data.GetBrandPageCategoryNavigationDataResponse
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.Image
import com.faire.proto.data.ReferralCandidate
import com.faire.proto.data.SearchRecommendedBrandsWithProductsResponse
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.referrals.r2b.R2BSetting.R2B_BYML_ONE_CLICK_REFERRAL_TILE_XP_261007
import com.faire.search.TestSearchServiceClient
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.settings.SettingsMutator
import com.faire.test.Requirement
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PAGE_SIZE = 4
private const val CATALOG_SIZE = 6
private const val REQUEST_ID = "brand-page-feed-compiler-request"
private const val RESULTS_HEADER_COMPONENT_NAME = "brand_page_results_header"
private const val NAV_CAROUSEL_COMPONENT_NAME = "brand_page_nav_shortcuts_carousel"
private const val NAV_CAROUSEL_IMAGE_URL = "https://cdn.faire.com/nav-carousel-image"
private const val NAV_CAROUSEL_FILTER_KEY = "category:women|apparel_2"
private const val NAV_CAROUSEL_DISPLAY_NAME = "Apparel"
private const val NAV_CAROUSEL_PRODUCT_COUNT = 7L
private const val BRAND_DEFAULT_IMAGE_KEY = "__brand_default__"
private const val BYML_COMPONENT_NAME = "web_brand_screen_similar_brands_carousel"
private const val REFERRAL_DISPLAY_NAME = "Searched Brand"
private const val REFERRAL_HERO_IMAGE_URL = "https://cdn.faire.com/referral-hero.png"
private const val REFERRAL_ETL_RUN_AT_MILLIS = 1_791_943_200_000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedLayoutCompilerIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var brandPageFeedLayoutCompiler: BrandPageFeedLayoutCompiler

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var similarBrandsTestHelper: SimilarBrandsTestHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var referralCandidateServingClient: FakeReferralCandidateServingClient

    @Inject
    private lateinit var brandCatnavNodeImageProvider: BrandCatnavNodeImageDynamoBackedDataProvider

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var products: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(IMMERSIVE_BRAND_TILE_BYML_XP_261124, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, true)
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, true)
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        products = (1..CATALOG_SIZE).map { testSetupHelper.createProductForBrand(brand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = products.map { it.token },
        )
    }

    @Test
    @Requirement("BPIS-29")
    fun `compiles grid tiles and pagination from a single catalog search through the feed graph`() {
        val response = getFirstPage()

        assertThat(catalogProductTokensOf(response)).containsExactlyElementsOf(
            products.take(PAGE_SIZE).map { it.token.id },
        )
        assertThat(response.productTokens).containsAll(products.take(PAGE_SIZE).map { it.token.id })
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1L)
            assertThat(pageSize).isEqualTo(PAGE_SIZE.toLong())
            assertThat(totalResults).isEqualTo(CATALOG_SIZE.toLong())
            assertThat(pageCount).isEqualTo(2L)
        }
        assertThat(searchServiceClient.getAllPreviousSearchBrandProductsRequests()).hasSize(1)
    }

    @Test
    @Requirement("BPIS-2")
    fun `coerces requested page size above 60 in response pagination and catalog search`() {
        val response = retailerUser.inSession {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
                request = GetBrandPageSDUIFilteredComponentsRequest(brandToken = brand.token.id),
                pageNumber = 1,
                pageSize = 100,
                requestId = REQUEST_ID,
            )
        }

        val searchRequest = searchServiceClient.getAllPreviousSearchBrandProductsRequests().single()
        assertThat(response.paginationData!!.pageSize).isEqualTo(60L)
        assertThat(searchRequest.paginationData!!.pageSize).isEqualTo(60L)
    }

    @Test
    fun `records grid product impressions on the control filtered-components path and container`() {
        getFirstPage()

        assertThat(impressionTester.getImpressionRequests().filter { it.requestId == REQUEST_ID }.map { it.path })
            .containsOnly(FILTERED_COMPONENTS)

        val catalogTokens = products.take(PAGE_SIZE).mapToSet { it.token.id }
        val gridImpressions = impressionTester.getProductImpressions()
            .filter { it.requestId == REQUEST_ID && it.productToken in catalogTokens }

        assertThat(gridImpressions.map { it.productToken }).containsExactlyInAnyOrderElementsOf(catalogTokens)
        assertThat(gridImpressions.map { it.path }).containsOnly(FILTERED_COMPONENTS)
        assertThat(gridImpressions.map { it.productSurfaceContainer })
            .containsOnly(ProductSurfaceContainer.BRAND_PAGE_PRODUCTS)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @Requirement("BPIS-7", "BPIS-32")
    fun `renders Brands You May Like on the last page when the short catalog collapses its slot there`() {
        val similarBrands = List(MIN_BYML_SIMILAR_BRANDS) { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        val lastPage = retailerUser.inSession {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
                request = GetBrandPageSDUIFilteredComponentsRequest(brandToken = brand.token.id),
                pageNumber = 2,
                pageSize = PAGE_SIZE,
                requestId = REQUEST_ID,
            )
        }

        assertThat(componentNamesOf(lastPage)).contains(BYML_COMPONENT_NAME)
        assertThat(catalogProductTokensOf(lastPage)).hasSize(CATALOG_SIZE - PAGE_SIZE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `each Brands You May Like copy records identical brand rows when the referral tile splits the carousel by viewport`() {
        settingsMutator.writeSingleValue(R2B_BYML_ONE_CLICK_REFERRAL_TILE_XP_261007, true)
        referralCandidateServingClient.selectTopResponse = servedReferralCandidateResponse()
        val similarBrands = List(MIN_BYML_SIMILAR_BRANDS) { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })

        val lastPage = getPage(pageNumber = 2)

        val bymlCopies = lastPage.layoutComponents!!.components.filter {
            it.loggingData?.componentName == BYML_COMPONENT_NAME
        }
        assertThat(bymlCopies).hasSizeGreaterThan(1)
        assertThat(bymlCopies.flatMap { it.viewports }).doesNotHaveDuplicates()
        assertThat(bymlCopies.flatMap { it.carouselComponent!!.tiles }.mapNotNull { it.referralPromptTile })
            .isNotEmpty()

        assertThat(impressionTester.getLayoutImpressions().filter { it.name == BYML_COMPONENT_NAME })
            .hasSize(bymlCopies.size)
        val renderedBrandTokens = bymlCopies.first().carouselComponent!!.tiles.mapNotNull { it.brandTile?.brand?.token }
        assertThat(renderedBrandTokens).isNotEmpty()
        val expectedBrandPath = "$FILTERED_COMPONENTS/$BYML_COMPONENT_NAME"
        val expectedBrandRowsPerCopy = renderedBrandTokens.mapIndexed { index, brandToken ->
            ExpectedBrandImpression(
                requestId = REQUEST_ID,
                brandToken = brandToken,
                position = index + 1,
                path = expectedBrandPath,
            )
        }
        assertThat(
            impressionTester.getBrandImpressions()
                .filter { it.requestId == REQUEST_ID }
                .map { ExpectedBrandImpression(it.requestId, it.brandToken, it.position, it.path) },
        ).containsExactlyInAnyOrderElementsOf(List(bymlCopies.size) { expectedBrandRowsPerCopy }.flatten())
        val gridTokens = products.drop(PAGE_SIZE).mapToSet { it.token.id }
        val gridImpressions = impressionTester.getProductImpressions()
            .filter { it.requestId == REQUEST_ID && it.productToken in gridTokens }
        assertThat(gridImpressions.map { it.productToken }).containsExactlyInAnyOrderElementsOf(gridTokens)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `each immersive Brands You May Like copy records identical brand and product rows when the referral tile splits the carousel by viewport`() {
        settingsMutator.writeSingleValue(IMMERSIVE_BRAND_TILE_BYML_XP_261124, true)
        settingsMutator.writeSingleValue(R2B_BYML_ONE_CLICK_REFERRAL_TILE_XP_261007, true)
        seedHomeLivingReferralCategoryImages()
        referralCandidateServingClient.selectTopResponse = servedReferralCandidateResponse()
        val similarBrands = List(MIN_BYML_SIMILAR_BRANDS) { similarBrandsTestHelper.buildBrand() }
        searchServiceClient.addRecommendedBrands(similarBrands.map { it.token })
        for (similarBrand in similarBrands) {
            searchServiceClient.addRecommendedBrandProducts(
                brandToken = similarBrand.token,
                products = List(PRODUCTS_PER_TILE) {
                    SearchRecommendedBrandsWithProductsResponse.Product(
                        productToken = testSetupHelper.createProductForBrand(similarBrand.token).token.id,
                    )
                },
            )
        }

        val onlyPage = getPage(pageNumber = 1, pageSize = CATALOG_SIZE)

        val bymlCopies = onlyPage.layoutComponents!!.components.filter {
            it.loggingData?.componentName == BYML_COMPONENT_NAME
        }
        assertThat(bymlCopies).hasSizeGreaterThan(1)
        assertThat(bymlCopies.flatMap { it.carouselComponent!!.tiles }.mapNotNull { it.referralPromptTile })
            .isNotEmpty()
        val renderedImmersiveTiles = bymlCopies.first().carouselComponent!!.tiles.mapNotNull { it.immersiveBrandTile }
        val renderedBrandTokens = renderedImmersiveTiles.mapNotNull { it.brandInfo?.brandToken }
        assertThat(renderedBrandTokens).isNotEmpty()
        assertThat(renderedImmersiveTiles).allSatisfy { tile ->
            assertThat(tile.productImages).hasSize(PRODUCTS_PER_TILE)
        }
        val expectedBymlPath = "$FILTERED_COMPONENTS/$BYML_COMPONENT_NAME"
        val expectedBrandRowsPerCopy = renderedBrandTokens.mapIndexed { index, brandToken ->
            ExpectedBrandImpression(
                requestId = REQUEST_ID,
                brandToken = brandToken,
                position = index + 1,
                path = expectedBymlPath,
            )
        }
        assertThat(
            impressionTester.getBrandImpressions()
                .filter { it.requestId == REQUEST_ID }
                .map { ExpectedBrandImpression(it.requestId, it.brandToken, it.position, it.path) },
        ).containsExactlyInAnyOrderElementsOf(List(bymlCopies.size) { expectedBrandRowsPerCopy }.flatten())

        val expectedProductRowsPerCopy = renderedImmersiveTiles
            .flatMap { it.productImages }
            .mapIndexed { index, productImage ->
                ExpectedProductImpression(
                    requestId = REQUEST_ID,
                    productToken = productImage.productToken,
                    impressionId = productImage.impressionId,
                    position = index + 1,
                    path = expectedBymlPath,
                )
            }
        assertThat(
            impressionTester.getProductImpressions()
                .filter { it.requestId == REQUEST_ID }
                .filter { it.productSurfaceContainer == ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS }
                .map { impression ->
                    ExpectedProductImpression(
                        requestId = impression.requestId,
                        productToken = impression.productToken,
                        impressionId = impression.impressionId,
                        position = impression.position,
                        path = impression.path,
                    )
                },
        ).containsExactlyInAnyOrderElementsOf(List(bymlCopies.size) { expectedProductRowsPerCopy }.flatten())
    }

    @Test
    fun `compiles the results header first for a nav UX treatment query search`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)

        val componentNames = componentNamesOf(
            getFirstPage(GetBrandPageSDUIFilteredComponentsRequest(brandToken = brand.token.id, query = "mug")),
        )

        assertThat(componentNames.first()).isEqualTo(RESULTS_HEADER_COMPONENT_NAME)
        assertThat(componentNames).doesNotContain(NAV_CAROUSEL_COMPONENT_NAME)
    }

    @Test
    fun `compiles the nav carousel first when BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514 is on for a mobile landing page`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, true)
        stubCategoryNavigationWithImage()

        val response = getFirstPage(mobileLandingRequest())

        val componentNames = componentNamesOf(response)
        assertThat(componentNames).doesNotContain(RESULTS_HEADER_COMPONENT_NAME)
        assertThat(catalogProductTokensOf(response)).hasSize(PAGE_SIZE)
        val layoutComponents = response.layoutComponents!!
        val firstIndex = layoutComponents.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            .mobileAndAbove.first().componentIndex!!
        val navCarousel = layoutComponents.components[firstIndex]
        with(navCarousel) {
            assertThat(carouselComponent).isNotNull()
            assertThat(tileWrapperComponent).isNull()
            assertThat(loggingData!!.componentName).isEqualTo(NAV_CAROUSEL_COMPONENT_NAME)
        }
        val apparelTile = navCarousel.carouselComponent!!.tiles.single {
            it.loggingData!!.instanceIdentifier == NAV_CAROUSEL_FILTER_KEY
        }
        with(apparelTile.squareImageTile!!) {
            assertThat(textLabel!!.slateTextSegments.single().content).isEqualTo(NAV_CAROUSEL_DISPLAY_NAME)
            assertThat(image!!.url).isEqualTo(NAV_CAROUSEL_IMAGE_URL)
        }
    }

    @Test
    fun `omits the nav carousel when BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514 is off for a mobile landing page`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514, false)

        val response = getFirstPage(mobileLandingRequest())

        assertThat(componentNamesOf(response))
            .doesNotContain(NAV_CAROUSEL_COMPONENT_NAME, RESULTS_HEADER_COMPONENT_NAME)
        assertThat(catalogProductTokensOf(response)).hasSize(PAGE_SIZE)
    }

    private fun getFirstPage(
        request: GetBrandPageSDUIFilteredComponentsRequest = GetBrandPageSDUIFilteredComponentsRequest(
            brandToken = brand.token.id,
        ),
    ): GetBrandPageSDUIFilteredComponentsResponse {
        return retailerUser.inSession {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
                request = request,
                pageNumber = 1,
                pageSize = PAGE_SIZE,
                requestId = REQUEST_ID,
            )
        }
    }

    private fun getPage(pageNumber: Int, pageSize: Int = PAGE_SIZE): GetBrandPageSDUIFilteredComponentsResponse {
        return retailerUser.inSession {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
                request = GetBrandPageSDUIFilteredComponentsRequest(brandToken = brand.token.id),
                pageNumber = pageNumber,
                pageSize = pageSize,
                requestId = REQUEST_ID,
            )
        }
    }

    private fun servedReferralCandidateResponse(): SelectTopReferralCandidateResponse {
        return SelectTopReferralCandidateResponse(
            served = ServedReferralCandidate(
                displayName = REFERRAL_DISPLAY_NAME,
                inputRequired = false,
                heroImage = Image(url = REFERRAL_HERO_IMAGE_URL),
                maxReward = FaireMoney(amountCents = 50_000, currency = "USD"),
                row = ReferralCandidateRowContext(
                    entityType = ReferralCandidate.EntityType.BRAND_LEAD_REFERRAL,
                    entityToken = Token.generate<BRAND_LEAD_REFERRAL>().id,
                    etlRunAt = REFERRAL_ETL_RUN_AT_MILLIS,
                    sourceType = ReferralTileSourceType.SEARCHED_BRAND.name,
                    generatorVersion = "searched_brand@1.0.0",
                    rankConfigVersion = "rank-v3.0",
                    heroImageType = ReferralCandidate.HeroImageType.RETAILER_CATEGORY,
                    avatarImageType = "MONOGRAM",
                    serverRankIndex = 0,
                ),
                viewWindow = ReferralCandidateViewWindow(windowViews = 1L, pinGeneration = 1),
            ),
        )
    }

    private fun mobileLandingRequest(): GetBrandPageSDUIFilteredComponentsRequest {
        return GetBrandPageSDUIFilteredComponentsRequest(
            brandToken = brand.token.id,
            clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE,
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
        )
    }

    private fun stubCategoryNavigationWithImage() {
        val imageToken = Token.generate<IMAGE>()
        testSetupHelper.createProductForBrand(
            brand.token,
            images = listOf(
                Image(
                    token = imageToken.id,
                    type = Image.Type.PRODUCT,
                    url = NAV_CAROUSEL_IMAGE_URL,
                    width = 100L,
                    height = 100L,
                ),
            ),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = brandCatnavNodeImageProvider,
            keyToValue = mapOf(
                BrandCatnavNodeImageDynamoBackedDataProvider.Key(brand.token, BRAND_DEFAULT_IMAGE_KEY) to
                    listOf(imageToken),
            ),
        )
        searchServiceClient.setBrandPageCategoryNavigationDataResponse(
            GetBrandPageCategoryNavigationDataRequest(brandToken = brand.token.id),
            GetBrandPageCategoryNavigationDataResponse(
                categoryNodes = listOf(
                    BrandPageCategoryNavigationNode(
                        filterKey = NAV_CAROUSEL_FILTER_KEY,
                        displayName = NAV_CAROUSEL_DISPLAY_NAME,
                        productCount = NAV_CAROUSEL_PRODUCT_COUNT,
                    ),
                ),
            ),
        )
    }

    private fun componentNamesOf(response: GetBrandPageSDUIFilteredComponentsResponse): List<String?> {
        return response.layoutComponents!!.components.map { it.loggingData?.componentName }
    }

    private fun seedHomeLivingReferralCategoryImages() {
        val homeLiving = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "home_living",
            englishDisplayName = "Home Decor",
            treeLevel = 1,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
            images = setOf(squareCategoryImage("home_living")),
        )
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "home_living|bedding",
            englishDisplayName = "Bedding",
            parentNodeToken = homeLiving.token,
            treeLevel = 2,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
            images = setOf(squareCategoryImage("home_living_bedding")),
        )
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "home_living|bath",
            englishDisplayName = "Bath",
            parentNodeToken = homeLiving.token,
            treeLevel = 2,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
            images = setOf(squareCategoryImage("home_living_bath")),
        )
    }

    private fun squareCategoryImage(id: String): Image {
        return Image(
            token = "i_${id}_sq",
            url = "https://cdn.faire.com/$id-$SQUARE_CATEGORY_IMAGE_TAG",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
    }

    private fun catalogProductTokensOf(response: GetBrandPageSDUIFilteredComponentsResponse): List<String> {
        val catalogTokens = products.mapToSet { it.token.id }
        return response.layoutComponents?.components.orEmpty().mapNotNull { component ->
            component.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier?.takeIf { it in catalogTokens }
        }
    }

    private data class ExpectedBrandImpression(
        val requestId: String?,
        val brandToken: String?,
        val position: Int?,
        val path: String?,
    )

    private data class ExpectedProductImpression(
        val requestId: String?,
        val productToken: String?,
        val impressionId: String?,
        val position: Int?,
        val path: String?,
    )
}
