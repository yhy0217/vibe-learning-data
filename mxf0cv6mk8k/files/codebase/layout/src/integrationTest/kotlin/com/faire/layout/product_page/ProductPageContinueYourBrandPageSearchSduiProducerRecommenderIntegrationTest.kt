package com.faire.layout.product_page

import com.faire.app.AppHeaders.APP_OS_ANDROID
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_ENABLED
import com.faire.layout.LayoutServiceSetting.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027
import com.faire.layout.OnClickEventNames.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
import com.faire.layout.OnClickEventNames.PDP_CONTINUE_YOUR_SEARCH_TYPEAHEAD_CAROUSEL
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.product_tiles.ProductTileSetting.PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.RankingBoost
import com.faire.proto.data.SearchBrandProductsRpcRequest
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.PRODUCT_PAGE_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer.BRAND_PAGE_PRODUCTS
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
import com.faire.search.SearchCoreSettings.BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124
import com.faire.search.TestSearchServiceClient
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

private const val QUERY = "candles"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private val FILTER_KEYS = listOf("category:Home Decor")

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_SEARCH)
internal class ProductPageContinueYourBrandPageSearchSduiProducerRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var sourceProduct: ProductEvent
    private lateinit var searchResults: List<ProductEvent>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brandToken = testSetupHelper.createBrand().token
        sourceProduct = testSetupHelper.createProductForBrand(brandToken = brandToken, taxonomyType = "Candles")
        searchResults = List(6) {
            testSetupHelper.createProductForBrand(brandToken = brandToken, taxonomyType = "Candles")
        }
        searchServiceClient.overrideProductsByBrand(
            brand = brandToken,
            productTokens = listOf(sourceProduct.token) + searchResults.map { it.token },
        )
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        settingAssignmentRecorder.reset()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `treatment assigns the experiment when the carousel is viewed, not when the page loads`() {
        val component = continueYourBrandPageSearchComponent(sourceProduct.token.id, brandPageSearchContext())

        assertThat(component.carouselComponent?.tiles).hasSize(searchResults.size)
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
        settingAssignmentRecorder.assertNoAssignments(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027)
    }

    @ParameterizedTest
    @EnumSource(Client::class)
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `control assigns the experiment when the carousel's slot is viewed, without showing a carousel`(client: Client) {
        settingsMutator.writeSingleValue(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027, false)
        impressionTester.clear()

        val component = continueYourBrandPageSearchComponent(
            productToken = sourceProduct.token.id,
            searchContext = brandPageSearchContext(),
            client = client,
        )

        assertThat(component.carouselComponent).isNull()
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
        settingAssignmentRecorder.assertNoAssignments(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027)
        assertThat(impressionTester.getProductImpressions().map { it.path })
            .doesNotContain("${ProductPageSduiCarousels.IMPRESSION_PATH}/$PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `kill switch removes the carousel and the experiment assignment from the page`() {
        settingsMutator.writeSingleValue(PDP_CONTINUE_YOUR_SEARCH_ENABLED, false)

        val components = retailerUser.getProductPageSDUIComponents(
            productToken = sourceProduct.token,
            brandPageSearchContext = brandPageSearchContext(),
        ).getComponents()

        assertThat(components.map { it.loggingData?.componentName })
            .doesNotContain(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
        assertThat(components.flatMap { it.onView }.mapNotNull { it.assignSetting?.settingName })
            .doesNotContain(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `control does not assign when the search would leave too few products for a carousel`() {
        settingsMutator.writeSingleValue(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027, false)
        searchServiceClient.overrideProductsByBrand(
            brand = brandToken,
            productTokens = listOf(sourceProduct.token) + searchResults.take(4).map { it.token },
        )

        val components = retailerUser.getProductPageSDUIComponents(
            productToken = sourceProduct.token,
            brandPageSearchContext = brandPageSearchContext(),
        ).getComponents()

        assertThat(components.flatMap { it.onView }.mapNotNull { it.assignSetting?.settingName })
            .doesNotContain(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `product page reached from a brand page search shows the rest of that search`() {
        val component = continueYourBrandPageSearchComponent(sourceProduct.token.id, brandPageSearchContext())

        assertThat(component.carouselComponent?.tiles).hasSize(searchResults.size)
        val containerDefinition = component.loggingData?.componentContainerDefinition?.productContainerDefinition
        assertThat(containerDefinition?.productSurfaceContainer).isEqualTo(PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
    }

    @ParameterizedTest
    @EnumSource(BrandPageSearchContext.Origin::class)
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel tiles log product impressions on the continue your search container`(origin: BrandPageSearchContext.Origin) {
        settingsMutator.writeSingleValue(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124, true)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        searchServiceClient.overrideBrandProductsPostSlottingCandidateSetId(POST_SLOTTING_CANDIDATE_SET_ID)
        impressionTester.clear()
        val componentName = if (origin == BrandPageSearchContext.Origin.SUGGESTIONS) {
            PDP_CONTINUE_YOUR_SEARCH_TYPEAHEAD_CAROUSEL
        } else {
            PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
        }
        val expectedVariant = if (origin == BrandPageSearchContext.Origin.SUGGESTIONS) {
            ProductContainerVariant.PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_TYPEAHEAD
        } else {
            ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
        }

        val component = continueYourBrandPageSearchComponent(
            productToken = sourceProduct.token.id,
            searchContext = brandPageSearchContext().copy(origin = origin),
        )
        val carousel = component.carouselComponent!!
        assertThat(carousel.tiles).allSatisfy { assertThat(it.productTile).isNotNull() }
        assertThat(component.loggingData!!.componentName).isEqualTo(componentName)
        assertThat(component.loggingData!!.componentContainerDefinition!!.productContainerDefinition!!.productContainerVariant)
            .isEqualTo(expectedVariant)

        val carouselImpressions = impressionTester.getProductImpressions()
            .filter { it.path == "${ProductPageSduiCarousels.IMPRESSION_PATH}/$componentName" }
        assertThat(carouselImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(searchResults.map { it.token.id })
        assertThat(carouselImpressions).allSatisfy { impression ->
            assertThat(impression.productSurfaceContainer).isEqualTo(PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
            assertThat(impression.productContainerVariant).isEqualTo(expectedVariant)
            assertThat(impression.containerName).isEqualTo(componentName)
        }
        val impressionRequest = impressionTester.getImpressionRequests()
            .single { it.path == ProductPageSduiCarousels.IMPRESSION_PATH }
        assertThat(impressionRequest.request).contains("\"product_token\":\"${sourceProduct.token.id}\"")
        assertThat(impressionRequest.productSurfaceContainers)
            .contains(PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL.name)
        assertThat(impressionRequest.productContainerVariants).contains(expectedVariant.name)
        carousel.assertProductImpressions(
            impressions = carouselImpressions,
            expectedRequestId = impressionRequest.requestId,
            expectedCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
    }

    @ParameterizedTest
    @EnumSource(Client::class)
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `typeahead treatment shows Shop all results and assigns on view independently of CYS`(client: Client) {
        settingsMutator.writeSingleValue(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027, false)
        settingsMutator.writeSingleValue(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124, true)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, true)

        val component = continueYourBrandPageSearchComponent(
            productToken = sourceProduct.token.id,
            searchContext = brandPageSearchContext().copy(origin = BrandPageSearchContext.Origin.SUGGESTIONS),
            client = client,
        )

        assertThat(component.carouselComponent!!.action!!.label).isEqualTo("Shop all results")
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124.name)
            .doesNotContain(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
        settingAssignmentRecorder.assertNoAssignments(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `typeahead control keeps an assignment carrier without serving product impressions`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124, false)
        impressionTester.clear()

        val component = continueYourBrandPageSearchComponent(
            productToken = sourceProduct.token.id,
            searchContext = brandPageSearchContext().copy(origin = BrandPageSearchContext.Origin.SUGGESTIONS),
        )

        assertThat(component.carouselComponent).isNull()
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124.name)
        settingAssignmentRecorder.assertNoAssignments(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124)
        assertThat(impressionTester.getProductImpressions().map { it.path })
            .doesNotContain("${ProductPageSduiCarousels.IMPRESSION_PATH}/$PDP_CONTINUE_YOUR_SEARCH_TYPEAHEAD_CAROUSEL")
    }

    @ParameterizedTest(name = "client = {0}, Slate carousel enabled = {1}")
    @CsvSource("WEB,false", "WEB,true", "IOS,false", "IOS,true", "ANDROID,false", "ANDROID,true")
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Back to my search preserves search on supported clients`(client: Client, slateCarouselEnabled: Boolean) {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, slateCarouselEnabled)
        val component = continueYourBrandPageSearchComponent(
            productToken = sourceProduct.token.id,
            searchContext = brandPageSearchContext(FILTER_KEYS),
            client = client,
        )
        val carousel = component.carouselComponent!!
        val onClick = if (slateCarouselEnabled) {
            val action = carousel.action!!
            assertThat(action.label).isEqualTo("Back to my search")
            action.onClick
        } else {
            val cta = carousel.ctaButton!!
            if (client == Client.WEB) {
                assertThat(cta.text).isEqualTo("Back to my search")
            } else {
                with(cta) {
                    assertThat(variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
                    assertThat(text).isNull()
                    assertThat(iconAndText).isNull()
                    assertThat(icon?.type).isEqualTo(FaireIcon.Type.ARROW)
                }
            }
            cta.onClick
        }
        val link = onClick.single().navigate!!.link!!
        if (client == Client.WEB) {
            assertThat(link).startsWith("/brand/${brandToken.id}?")
        } else {
            assertThat(link.toHttpUrl().encodedPath).isEqualTo("/brand/${brandToken.id}")
        }
        assertThat(carousel.tiles).hasSize(searchResults.size)
        assertThat(carousel.tiles.mapNotNull { it.buttonTile }).isEmpty()
        with("https://retailer.example".toHttpUrl().resolve(link)!!) {
            assertThat(pathSegments).containsExactly("brand", brandToken.id)
            assertThat(queryParameter("q")).isEqualTo(QUERY)
            assertThat(queryParameter("filters")).isEqualTo(FILTER_KEYS.joinToString(","))
            assertThat(queryParameter("scrollToGrid")).isEqualTo("true")
            assertThat(queryParameter("fc")).isEqualTo("true")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `on web no product page carousel tile carries a navigate action`() {
        val components = retailerUser.getProductPageSDUIComponents(
            productToken = sourceProduct.token,
            brandPageSearchContext = brandPageSearchContext(),
        ).getComponents()
        val continueYourSearchTiles = components
            .single { it.loggingData?.componentName == PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL }
            .carouselComponent
            ?.tiles
        val carouselTiles = components.flatMap { it.carouselComponent?.tiles.orEmpty() }

        assertThat(continueYourSearchTiles).hasSize(searchResults.size)
        assertThat(carouselTiles.flatMap { it.onClick }.mapNotNull { it.navigate }).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `product page reruns the brand page grid's search without asking for grid-view settings`() {
        retailerUser.getBrandPageFilteredComponents(
            brandToken = brandToken,
            pageNumber = 1L,
            query = QUERY,
            rankingBoost = RankingBoost(),
        )
        val gridSearch = searchServiceClient.getPreviousSearchBrandProductsRequest()!!

        retailerUser.getProductPageSDUIComponents(
            productToken = sourceProduct.token,
            brandPageSearchContext = brandPageSearchContext(),
        )
        val productPageSearch = searchServiceClient.getAllPreviousSearchBrandProductsRequests()
            .single { it.referrer?.referrerType == PRODUCT_PAGE_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL }

        assertThat(gridSearch.productContainerDefinition?.productSurfaceContainer).isEqualTo(BRAND_PAGE_PRODUCTS)
        assertThat(productPageSearch.withoutPerRequestFields())
            .isEqualTo(
                gridSearch.withoutPerRequestFields().copy(
                    caller = SearchBrandProductsRpcRequest.Caller.PDP_CONTINUE_BRAND_PAGE_SEARCH,
                    returnSettingsToAssignOnGridView = false,
                    productContainerDefinition = null,
                ),
            )
        assertThat(productPageSearch.referrer?.referrerRequestId).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `tapping a carousel tile opens the next product page with the same search and its carousel`() {
        val hopLink = actionScopedRequestInformationProvider.asMobileClient {
            continueYourBrandPageSearchCarousel(sourceProduct.token.id, brandPageSearchContext(FILTER_KEYS))
                .tiles
                .first()
                .onClick
                .single()
                .navigate!!
                .link!!
                .toHttpUrl()
        }

        val hopContext = BrandPageSearchContextFactory.fromBrandSearchParams(
            brandSearchQuery = hopLink.queryParameter("bQ"),
            brandSearchFilters = hopLink.queryParameterValues("bF").filterNotNull(),
        )!!
        actionScopedRequestInformationProvider.asMobileClient {
            continueYourBrandPageSearchCarousel(hopLink.pathSegments.last(), hopContext)
        }
        val reruns = searchServiceClient.getAllPreviousSearchBrandProductsRequests()
            .filter { it.referrer?.referrerType == PRODUCT_PAGE_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL }

        assertThat(hopContext.query).isEqualTo(QUERY)
        assertThat(hopContext.filterKeys).containsExactlyElementsOf(FILTER_KEYS)
        assertThat(reruns).hasSize(2)
        with(reruns.last()) {
            assertThat(query).isEqualTo(QUERY)
            assertThat(filterKeys).containsExactlyElementsOf(FILTER_KEYS)
        }
    }

    @ParameterizedTest(name = "renderable product tiles enabled = {0}")
    @ValueSource(booleans = [false, true])
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel tiles do not include the find similar action`(renderableTilesEnabled: Boolean) {
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, renderableTilesEnabled)

        val tiles = continueYourBrandPageSearchCarousel(sourceProduct.token.id, brandPageSearchContext()).tiles

        assertThat(tiles).hasSize(searchResults.size)
        assertThat(tiles).allSatisfy { tile ->
            if (renderableTilesEnabled) {
                val renderableTile = tile.renderableProductTile!!
                assertThat(renderableTile.actions?.mediaOverlayBottomStart?.findSimilar).isNull()
            } else {
                val productTile = tile.productTile!!
                assertThat(productTile.product!!.findSimilarProductsMetadata).isNull()
            }
        }
    }

    enum class Client {
        WEB,
        IOS,
        ANDROID,
    }

    private fun continueYourBrandPageSearchCarousel(
        productToken: String,
        searchContext: BrandPageSearchContext,
    ): CarouselComponent = continueYourBrandPageSearchComponent(productToken, searchContext).carouselComponent
        ?: error("The continue your search component is not a carousel")

    private fun continueYourBrandPageSearchComponent(
        productToken: String,
        searchContext: BrandPageSearchContext,
        client: Client = Client.WEB,
    ): Component {
        val fetchComponents = {
            retailerUser.getProductPageSDUIComponents(
                productToken = productToken.toToken(),
                brandPageSearchContext = searchContext,
            ).getComponents()
        }
        val components = when (client) {
            Client.WEB -> fetchComponents()
            Client.IOS -> actionScopedRequestInformationProvider.asMobileClient(
                appOs = APP_OS_IOS,
                block = fetchComponents,
            )
            Client.ANDROID -> actionScopedRequestInformationProvider.asMobileClient(
                appOs = APP_OS_ANDROID,
                block = fetchComponents,
            )
        }
        val componentName = if (searchContext.origin == BrandPageSearchContext.Origin.SUGGESTIONS) {
            PDP_CONTINUE_YOUR_SEARCH_TYPEAHEAD_CAROUSEL
        } else {
            PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
        }
        return components.singleOrNull { it.loggingData?.componentName == componentName }
            ?: error("No continue your search carousel in ${components.map { it.loggingData?.componentName }}")
    }

    private fun brandPageSearchContext(filterKeys: List<String> = listOf()): BrandPageSearchContext =
        BrandPageSearchContext(
            query = QUERY,
            filterKeys = filterKeys,
        )
}

private fun SearchBrandProductsRpcRequest.withoutPerRequestFields(): SearchBrandProductsRpcRequest =
    copy(paginationData = null, requestId = null, referrer = null)
