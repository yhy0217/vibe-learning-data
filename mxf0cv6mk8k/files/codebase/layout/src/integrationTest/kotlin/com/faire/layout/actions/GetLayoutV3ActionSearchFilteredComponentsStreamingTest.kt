package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.FilterSection
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.SearchPageStreamEvent
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric.Labels.IS_PAGE_ONE
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric.Labels.STAGE
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric.Stage
import com.faire.search.settings.SearchProductPageSettings
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_SEARCH_CONTAINER = "default_search_container"
private const val SUGGESTED_BRAND_PRODUCTS_COMPONENT_NAME = "SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS"
private const val IRRELEVANCE_CAROUSEL_COMPONENT_NAME = "SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchFilteredComponentsStreamingTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = ProductSearchPageTemplates()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    fun `streaming endpoint emits both filtered components and refinements events`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val priceSection = RefinementSection(
            singleSelect = RefinementSection.SingleSelect(),
            fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
            displayHeader = "Price",
        )
        val topShopPill = RefinementPill(
            toggle = RefinementPill.Toggle(
                key = "top_shop",
                displayName = "Top Shop",
                state = RefinementPill.State.NOT_SELECTED,
            ),
            fieldName = FilterSection.FieldName.TOP_SHOP,
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementSections = listOf(priceSection),
                    refinementPills = listOf(topShopPill),
                ),
                totalProductsCount = 3,
            ),
        )

        val events = retailerUser.getSearchPageSDUIStream(
            query = "test",
            pageNumber = 1L,
            doQuerySpellCheck = false,
        )

        assertThat(events).hasSize(2)

        val parsedEvents = events.map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }

        val filteredComponents = parsedEvents.single { it.filteredComponents != null }.filteredComponents!!
        val productTokenIds = filteredComponents.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token }
        val expectedProductTokenIds = products.map { it.token.id }
        assertThat(productTokenIds).containsExactlyInAnyOrderElementsOf(expectedProductTokenIds)

        val refinements = parsedEvents.single { it.refinements != null }.refinements!!
        assertThat(refinements.totalProductsCount).isEqualTo(3)
        assertThat(refinements.bar!!.refinementPills).isEqualTo(listOf(topShopPill))
        assertThat(refinements.menu!!.sections.drop(1)).isEqualTo(listOf(priceSection))
        with(searchServiceClient.getProcessQueryTextRequest()!!) {
            assertThat(doQuerySpellCheck).isFalse()
            assertThat(disableQueryRewrite).isTrue()
        }

        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAMING_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_FIRST_EVENT,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_COMPLETE,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_COMPLETE,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `streaming endpoint emits first 12 product tiles then remainder then refinements`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(20) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val impressionIds = products.map { impressionsRecorder.generateImpressionId() }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = impressionIds,
        )

        val priceSection = RefinementSection(
            singleSelect = RefinementSection.SingleSelect(),
            fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
            displayHeader = "Price",
        )
        val topShopPill = RefinementPill(
            toggle = RefinementPill.Toggle(
                key = "top_shop",
                displayName = "Top Shop",
                state = RefinementPill.State.NOT_SELECTED,
            ),
            fieldName = FilterSection.FieldName.TOP_SHOP,
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementSections = listOf(priceSection),
                    refinementPills = listOf(topShopPill),
                ),
                totalProductsCount = 20,
            ),
        )

        val events = retailerUser.getSearchPageSDUIStream(
            query = "test",
            pageNumber = 1L,
        )

        val parsedEvents = events.map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
        val filteredComponents = parsedEvents.mapNotNull { it.filteredComponents }
        assertThat(filteredComponents).hasSize(2)

        val firstGridTokens = filteredComponents[0].mainGridProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token }
        val remainderGridTokens = filteredComponents[1].mainGridProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token }
        val expectedTokens = products.map { it.token.id }

        assertThat(firstGridTokens).hasSize(12)
        assertThat(remainderGridTokens).hasSize(8)
        assertThat(firstGridTokens + remainderGridTokens).containsExactlyElementsOf(expectedTokens)
        assertThat(filteredComponents[0].paginationData!!.totalResults).isEqualTo(20)
        assertThat(filteredComponents[1].paginationData!!.totalResults).isEqualTo(20)
        assertThat(filteredComponents[1].aboveFilterBarLayoutComponents?.components.orEmpty()).isEmpty()
        assertThat(filteredComponents[0].layoutComponents!!.layout!!.flowLayout!!.componentWidths).isNull()
        assertThat(filteredComponents[1].layoutComponents!!.layout!!.flowLayout!!.componentWidths).isNull()

        val refinements = parsedEvents.single { it.refinements != null }.refinements!!
        assertThat(refinements.totalProductsCount).isEqualTo(20)
        assertThat(refinements.bar!!.refinementPills).isEqualTo(listOf(topShopPill))
        assertThat(refinements.menu!!.sections.drop(1)).isEqualTo(listOf(priceSection))

        assertThat(searchServiceClient.getProcessQueryTextRequest()!!.requestId)
            .isEqualTo(filteredComponents[0].requestId)
        assertThat(searchServiceClient.getPreviousSearchProductFilterRequest()!!.requestId)
            .isEqualTo(filteredComponents[0].requestId)

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(requestId).isEqualTo(filteredComponents[0].requestId)
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/test")
            assertThat(productSurfaceContainers).isEqualTo(
                listOf(
                    SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                    SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL,
                    SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS,
                ).joinToString(", "),
            )
        }

        val productImpressions = impressionTester.getProductImpressions()
            .filter { it.containerName == DEFAULT_SEARCH_CONTAINER }
            .sortedBy { it.position }
        assertThat(productImpressions).hasSize(20)
        assertThat(productImpressions.map { it.productToken }).containsExactlyElementsOf(expectedTokens)
        assertThat(productImpressions.map { it.position }).containsExactlyElementsOf((1..20).toList())
        assertThat(productImpressions.map { it.impressionId }).containsExactlyElementsOf(impressionIds)
        assertThat(productImpressions.map { it.requestId }).containsOnly(impressionRequest.requestId)
        assertThat(productImpressions.map { it.containerName }).containsOnly(DEFAULT_SEARCH_CONTAINER)
        assertThat(productImpressions.map { it.productSurfaceContainer }).containsOnly(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS)
        assertThat(productImpressions.map { it.productContainerVariant }).containsOnly(PRODUCT_CONTAINER_VARIANT_EMPTY)

        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAMING_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_FIRST_EVENT,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_COMPLETE,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_COMPLETE,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `unary endpoint records unary enrichment start and complete latency only`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(13) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )
        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 2L,
        )

        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_COMPLETE,
                IS_PAGE_ONE withValue true,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_ENRICHMENT_START,
                IS_PAGE_ONE withValue false,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.UNARY_COMPLETE,
                IS_PAGE_ONE withValue false,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAMING_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_FIRST_EVENT,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_COMPLETE,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `every product tile on both events has a layout slot in every viewport`() {
        settingsMutator.writeSingleValue(SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922, false)
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(24) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.MEDIUM,
        )

        val filteredComponents = streamFilteredComponents()
        assertThat(filteredComponents).hasSize(2)
        assertThat(filteredComponents[0].mainGridProductComponents()).hasSize(12)
        assertThat(filteredComponents[1].mainGridProductComponents()).hasSize(12)
        assertThat(filteredComponents[0].irrelevanceProductComponents()).hasSize(2)

        val firstComponents = filteredComponents[0].layoutComponents!!.components
        val remainderComponents = filteredComponents[1].layoutComponents!!.components
        assertThat(remainderComponents.map { it.loggingData?.componentName }).doesNotContain(IRRELEVANCE_CAROUSEL_COMPONENT_NAME)
        val expectedTileIndices = (firstComponents + remainderComponents).withIndex()
            .filter { it.value.tileWrapperComponent?.tile?.productWithBrandInfoTile != null }
            .mapToSet { it.index }
        assertThat(expectedTileIndices).hasSize(24)
        val carouselIndex = firstComponents.indexOfFirst {
            it.loggingData?.componentName == IRRELEVANCE_CAROUSEL_COMPONENT_NAME
        }
        assertThat(carouselIndex).isNotNegative()

        val firstConfigs = filteredComponents[0].layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        val remainderConfigs = filteredComponents[1].layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        val configsByViewport = listOf(
            firstConfigs.mobileAndAbove + remainderConfigs.mobileAndAbove,
            firstConfigs.tabletAndAbove + remainderConfigs.tabletAndAbove,
            firstConfigs.desktopAndAbove + remainderConfigs.desktopAndAbove,
            firstConfigs.xLargeAndAbove + remainderConfigs.xLargeAndAbove,
        )
        for (configs in configsByViewport) {
            val referencedTileIndices = configs.mapToSet { it.componentIndex }.intersect(expectedTileIndices)
            assertThat(referencedTileIndices).isEqualTo(expectedTileIndices)
        }
        val desktopTileWidths = (firstConfigs.desktopAndAbove + remainderConfigs.desktopAndAbove)
            .filter { it.componentIndex in expectedTileIndices }
            .map { it.componentWidth }
        assertThat(desktopTileWidths).hasSize(24).containsOnly(20f)

        assertThat(firstConfigs.mobileAndAbove.map { it.componentIndex }).contains(carouselIndex)
        assertThat(firstConfigs.desktopAndAbove.map { it.componentIndex }).doesNotContain(carouselIndex)
        assertThat(remainderConfigs.desktopAndAbove.map { it.componentIndex }).contains(carouselIndex)
        val desktopTilesBeforeCarousel = (firstConfigs.desktopAndAbove + remainderConfigs.desktopAndAbove)
            .takeWhile { it.componentIndex != carouselIndex }
            .count { it.componentIndex in expectedTileIndices }
        assertThat(desktopTilesBeforeCarousel).isEqualTo(20)
    }

    @Test
    fun `chunked streaming keeps brand search in first event above-filter`() {
        val gridBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val suggestedBrand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(20) { testSetupHelper.createProductForBrand(brandToken = gridBrand.token) }
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = suggestedBrand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val filteredComponents = retailerUser.getSearchPageSDUIStream(query = "test", pageNumber = 1L)
            .map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
            .mapNotNull { it.filteredComponents }
        assertThat(filteredComponents).hasSize(2)

        val firstAboveFilter = filteredComponents[0].aboveFilterBarLayoutComponents!!
        val brandTileIndices = firstAboveFilter.components.withIndex()
            .filter { it.value.loggingData?.componentName == SUGGESTED_BRAND_PRODUCTS_COMPONENT_NAME }
            .mapToSet { it.index }
        assertThat(brandTileIndices).hasSize(2)
        val brandTileWidths = firstAboveFilter.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!.xLargeAndAbove
            .filter { it.componentIndex in brandTileIndices }
            .map { it.componentWidth }
        assertThat(brandTileWidths).hasSize(2).doesNotContain(100f)

        val expectedTokens = products.map { it.token.id }
        val firstGridTokens = filteredComponents[0].mainGridProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token }
        assertThat(firstGridTokens).containsExactlyElementsOf(expectedTokens.take(12))

        with(filteredComponents[1]) {
            assertThat(aboveFilterBarLayoutComponents?.components.orEmpty()).isEmpty()
            val remainderGridTokens = mainGridProductComponents()
                .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token }
            assertThat(remainderGridTokens).containsExactlyElementsOf(expectedTokens.drop(12))
            assertThat(layoutComponents!!.components.map { it.loggingData?.componentName })
                .doesNotContain(SUGGESTED_BRAND_PRODUCTS_COMPONENT_NAME)
        }
    }

    @Test
    fun `remainder event follows the first event vertical tiles decision when there is no brand search`() {
        settingsMutator.writeSingleValue(VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = createProductsWithImages(brand.token, count = 12, width = 400L, height = 500L) +
            createProductsWithImages(brand.token, count = 8, width = 500L, height = 500L)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val filteredComponents = streamFilteredComponents()

        assertThat(filteredComponents).hasSize(2)
        assertThat(filteredComponents[0].mainGridProductTiles()).hasSize(12)
            .allMatch { it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT }
        assertThat(filteredComponents[1].mainGridProductTiles()).hasSize(8)
            .allMatch { it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT }
    }

    @Test
    fun `remainder event keeps the main grid square when a brand search carousel decides orientation`() {
        settingsMutator.writeSingleValue(VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        val gridBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val suggestedBrand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val gridProducts = createProductsWithImages(gridBrand.token, count = 20, width = 400L, height = 500L)
        val brandSearchProducts = createProductsWithImages(suggestedBrand.token, count = 2, width = 500L, height = 500L)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = gridProducts.map { it.token },
            productImpressionIds = gridProducts.map { impressionsRecorder.generateImpressionId() },
        )
        val filteredComponentsWithoutBrandSearch = streamFilteredComponents()
        assertThat(filteredComponentsWithoutBrandSearch).hasSize(2)
        assertThat(filteredComponentsWithoutBrandSearch.flatMap { it.mainGridProductTiles() }).hasSize(20)
            .allMatch { it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = gridProducts.map { it.token },
            productImpressionIds = gridProducts.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )
        val filteredComponentsWithBrandSearch = streamFilteredComponents()

        assertThat(filteredComponentsWithBrandSearch).hasSize(2)
        assertThat(filteredComponentsWithBrandSearch[0].brandSearchProductTiles()).hasSize(2)
            .allMatch { it.imageOrientation == null }
        assertThat(filteredComponentsWithBrandSearch[0].mainGridProductTiles()).hasSize(12)
            .allMatch { it.imageOrientation == null }
        assertThat(filteredComponentsWithBrandSearch[1].mainGridProductTiles()).hasSize(8)
            .allMatch { it.imageOrientation == null }
    }

    @Test
    fun `streaming endpoint skips refinements when the request asks to skip them`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val events = retailerUser.getSearchPageSDUIStream(
            query = "test",
            pageNumber = 2L,
            skipRefinements = true,
        )

        val parsedEvents = events.map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
        assertThat(parsedEvents).hasSize(1)
        assertThat(parsedEvents.single().filteredComponents).isNotNull()
        assertThat(parsedEvents.single().refinements).isNull()
        assertThat(searchServiceClient.getPreviousSearchProductFilterRequest()).isNull()

        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAMING_ENRICHMENT_START,
                IS_PAGE_ONE withValue false,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAM_FIRST_EVENT,
                IS_PAGE_ONE withValue false,
            )
            .recordedAtLeastOneMetric()
        assertThatMetric(SearchPageProductEnrichmentLatencyMetric)
            .withLabels(
                STAGE withValue Stage.STREAMING_ENRICHMENT_START,
                IS_PAGE_ONE withValue true,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `streaming endpoint still emits refinements on later pages when not asked to skip them`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(),
                totalProductsCount = 3,
            ),
        )

        val events = retailerUser.getSearchPageSDUIStream(
            query = "test",
            pageNumber = 2L,
        )

        val parsedEvents = events.map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
        assertThat(parsedEvents).hasSize(2)
        assertThat(parsedEvents.single { it.refinements != null }.refinements!!.totalProductsCount).isEqualTo(3)
        assertThat(searchServiceClient.getPreviousSearchProductFilterRequest()).isNotNull()
    }

    @Test
    fun `streaming endpoint returns 400 for a blank query without a mission`() {
        assertThatThrownBy {
            retailerUser.getSearchPageSDUIStream(
                query = "  ",
                pageNumber = 1L,
            )
        }.isBadRequest("Search query must not be blank")
        assertThat(searchServiceClient.getProcessQueryTextRequest()).isNull()
    }

    @Test
    fun `streaming endpoint returns 400 when neither query nor mission is provided`() {
        assertThatThrownBy {
            retailerUser.getSearchPageSDUIStream(
                query = null,
                pageNumber = 1L,
            )
        }.isBadRequest("Must provide either query or missionToken")
        assertThat(searchServiceClient.getProcessQueryTextRequest()).isNull()
    }

    private fun streamFilteredComponents(): List<GetSearchPageSDUIFilteredComponentsResponse> {
        return retailerUser.getSearchPageSDUIStream(query = "test", pageNumber = 1L)
            .map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
            .mapNotNull { it.filteredComponents }
    }

    private fun createProductsWithImages(
        brandToken: Token<BRAND>,
        count: Int,
        width: Long,
        height: Long,
    ): List<ProductEvent> {
        return List(count) { index ->
            testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "${width}x${height}_$index.jpg",
                        width = width,
                        height = height,
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }
    }

    private fun GetSearchPageSDUIFilteredComponentsResponse.mainGridProductTiles(): List<LeanProductTile> {
        return mainGridProductComponents().mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }
    }

    private fun GetSearchPageSDUIFilteredComponentsResponse.brandSearchProductTiles(): List<LeanProductTile> {
        return aboveFilterBarLayoutComponents!!.components
            .filter { it.loggingData?.componentName == SUGGESTED_BRAND_PRODUCTS_COMPONENT_NAME }
            .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product }
    }
}
