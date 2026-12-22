package com.faire.layout.actions

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponent
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.ExplicitLocaleStringTranslator
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Action
import com.faire.proto.data.BrandOffFaireQueryRewritingResponse
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.QuerySpellCheckResponse
import com.faire.proto.data.QueryTransformationResult
import com.faire.proto.data.QueryTransformationResult.QueryTransformationType
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.languages.Language
import com.faire.proto.search.ContainerType
import com.faire.search.LayoutSDUISearchPageMetric
import com.faire.search.LayoutSDUISearchPageMetric.Labels.APP_IDENTIFIER
import com.faire.search.LayoutSDUISearchPageMetric.Labels.APP_OS
import com.faire.search.LayoutSDUISearchPageMetric.Labels.ERROR_STAGE
import com.faire.search.LayoutSDUISearchPageMetric.Labels.PATH
import com.faire.search.LayoutSDUISearchPageNoResultsMetric
import com.faire.search.LayoutSDUISearchPageNoResultsMetric.Labels.CLIENT_TYPE
import com.faire.search.QueryProductsRequestData
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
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
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import com.faire.proto.data.TextDecorator as SduiTextDecorator

private const val ANDROID_APP_FUNCTION_SEARCH_CONTAINER = "android_app_function_search"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchFilteredComponentsTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var stringTranslator: ExplicitLocaleStringTranslator

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922, false)
    }

    @Test
    fun `search page sdui endpoint forwards processed query and merged filter keys to search service v2`() {
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = "processed_query_placeholder",
                rawUserQueryText = "query",
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = "",
                    englishQuery = "",
                    normalizedQuery = "",
                    normalizedRequestQuery = "",
                    normalizedUnaccentedRequestQuery = "",
                ),
                inferredFilterKeys = listOf("inferred_key", "filter_key_1"),
                detectedInputType = SearchInputType.SEARCH_INPUT_TYPE_NATURAL_LANGUAGE,
            ),
        )

        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "query",
            pageNumber = 2L,
            filterKeys = listOf("filter_key_1", "filter_key_2"),
            doQuerySpellCheck = false,
            imageId = "image-id",
        )

        with(searchServiceClient.getPreviousSearchProductsSduiV2Request()!!) {
            assertThat(processQueryTextResponse!!.rawUserQueryText).isEqualTo("query")
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo("processed_query_placeholder")
            assertThat(processQueryTextResponse!!.detectedInputType)
                .isEqualTo(SearchInputType.SEARCH_INPUT_TYPE_NATURAL_LANGUAGE)
            assertThat(processQueryTextResponse!!.queryTransformationResults).isEmpty()

            assertThat(queryProductsRequest!!.query).isEqualTo("processed_query_placeholder")
            // search service expects 0-based page number on logged-in web
            assertThat(queryProductsRequest!!.pageNumber).isEqualTo(1)
            assertThat(queryProductsRequest!!.pageSize).isEqualTo(6)
            assertThat(queryProductsRequest!!.filterKeys).containsExactly("inferred_key", "filter_key_1", "filter_key_2")
            assertThat(queryProductsRequest!!.isOneBasedPageNumber).isFalse()
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isFalse()
            assertThat(queryProductsRequest!!.returnRetrievalAndRankingDebugInfo).isFalse()
            assertThat(queryProductsRequest!!.enableBrandOffFaireQueryRewrite).isFalse()
            assertThat(queryProductsRequest!!.imageId).isEqualTo("image-id")

            assertThat(dataFetchIdentifiers!!.rootDataFetchId).isNotNull()
        }
    }

    @Test
    fun `search page sdui records ANDROID_APP_FUNCTION referrer and containerName for analytics`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val impressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "candles",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionId),
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "candles",
            pageNumber = 1L,
            containerName = ANDROID_APP_FUNCTION_SEARCH_CONTAINER,
            referrerType = SearchRequestReferrerType.ANDROID_APP_FUNCTION,
        )

        with(searchServiceClient.getProcessQueryTextRequest()!!) {
            assertThat(referrerType).isEqualTo(SearchRequestReferrerType.ANDROID_APP_FUNCTION)
        }

        with(searchServiceClient.getPreviousSearchProductsSduiV2Request()!!) {
            assertThat(queryProductsRequest!!.referrer).isEqualTo(
                SearchRequestReferrer(referrerType = SearchRequestReferrerType.ANDROID_APP_FUNCTION),
            )
        }

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(gson.fromJson<QueryProductsRequestData>(request).referrer).isEqualTo(
                SearchRequestReferrer(referrerType = SearchRequestReferrerType.ANDROID_APP_FUNCTION),
            )
            assertThat(requestId).isNotNull()
        }

        val productImpressions = impressionTester.getProductImpressions()
            .filter { it.impressionId == impressionId }
        assertThat(productImpressions.map { it.containerName }).containsOnly(ANDROID_APP_FUNCTION_SEARCH_CONTAINER)
        assertThat(productImpressions.map { it.requestId }).containsOnly(impressionRequest.requestId)
    }

    @Test
    fun `search page sdui endpoint forwards all request parameters to search service v2`() {
        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
            doQuerySpellCheck = true,
            referrerType = SearchRequestReferrerType.PRODUCT_SEARCH_RELATED_SUGGESTIONS,
            inputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT,
            returnRetrievalAndRankingDebugInfo = true,
            enableBrandOffFaireQueryRewrite = true,
            imageId = "image-id",
        )

        with(searchServiceClient.getProcessQueryTextRequest()!!) {
            assertThat(referrerType).isEqualTo(SearchRequestReferrerType.PRODUCT_SEARCH_RELATED_SUGGESTIONS)
            assertThat(inputType).isEqualTo(SearchInputType.SEARCH_INPUT_TYPE_TEXT)
        }

        val sduiV2Request = searchServiceClient.getPreviousSearchProductsSduiV2Request()!!
        with(sduiV2Request.processQueryTextResponse!!) {
            assertThat(rawQueryText).isEqualTo("test")
            assertThat(queryTransformationResults.single().queryTransformationType)
                .isEqualTo(QueryTransformationType.SPELL_CHECK)
        }
        with(sduiV2Request.queryProductsRequest!!) {
            assertThat(query).isEqualTo("test")
            assertThat(pageNumber).isEqualTo(0L)
            assertThat(pageSize).isEqualTo(6)
            assertThat(filterKeys).isEmpty()
            assertThat(isOneBasedPageNumber).isFalse()
            assertThat(doQuerySpellCheck).isTrue()
            assertThat(returnRetrievalAndRankingDebugInfo).isTrue()
            assertThat(enableBrandOffFaireQueryRewrite).isTrue()
            assertThat(imageId).isEqualTo("image-id")
        }
        assertThat(sduiV2Request.dataFetchIdentifiers!!.rootDataFetchId).isNotNull()
        assertThat(sduiV2Request.requestedContainers.map { it.type }).contains(ContainerType.PRIMARY_GRID)
        assertThat(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()).isNull()
    }

    @Test
    fun `search page no filters empty response`() {
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )
        assertThat(response.showFilters).isFalse()

        // show brands off faire on empty result page
        val orderedComponents = response.layoutComponents!!.getComponentsInRenderedOrder()
        val noResultsHeader = orderedComponents.getAndAssertComponent<HeaderComponent>(0)
        with(noResultsHeader.style!!) {
            assertThat(bottomSpacing).isEqualTo(Spacing.XXXL)
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(topSpacing).isEqualTo(Spacing.XXXL)
        }
        assertThat(noResultsHeader.isRequiredForInteractivity).isTrue()
        with(noResultsHeader.headerComponent!!) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(title!!.style!!.decorator).isEqualTo(TextDecorator.EMPHASIS)
            assertThat(title!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(title!!.text).isEqualTo("No results match \"test\"")
            assertThat(subTitle!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(subTitle!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(subTitle!!.text).isEqualTo("Try searching other keywords.")
        }
        with(noResultsHeader.loggingData!!) {
            assertThat(componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
            assertThat(requestId).isNotNull()
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(mobileAndAbove).isEqualTo(Spacing.XS)
        }

        assertThat(response.paginationData).isNull()
        assertThatMetric(LayoutSDUISearchPageNoResultsMetric)
            .withLabels(CLIENT_TYPE.withAnyValue)
            .recordedAtLeastOneMetric()
        assertNoErrorMetrics()
    }

    @Test
    fun `search page no filters empty response uses header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )
        val orderedComponents = response.layoutComponents!!.getComponentsInRenderedOrder()
        val component = orderedComponents.getAndAssertComponent<HeaderCommunityComponent>(0)
        assertThat(component.headerComponent).isNull()
        with(component.loggingData!!) {
            assertThat(componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
        }
        with(component.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("No results match \"test\"")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleSegment.decorators).containsExactly(SduiTextDecorator.EMPHASIS)
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isEqualTo("Try searching other keywords.")
            assertThat(subtitleActionLabel).isNull()
            assertThat(subtitleActionOnClick).isEmpty()
            assertThat(textJustification).isEqualTo(TextJustification.CENTER)
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page with filters empty response uses header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf("abc"),
            pageNumber = 1L,
        )
        val component = response.layoutComponents!!.components.single {
            it.loggingData?.componentName == "NO_RESULTS_HEADER_COMPONENT"
        }
        assertThat(component.headerComponent).isNull()
        with(component.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("No results match these filters")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleSegment.decorators).containsExactly(SduiTextDecorator.EMPHASIS)
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isEqualTo("Adjust or clear your filters to see more results.")
            assertThat(subtitleActionLabel).isEqualTo("Clear filters")
            assertThat(subtitleActionOnClick).containsExactly(
                Action(clearFilter = ClearFilterAction()),
                Action(
                    logEvent = LoggingAction(
                        eventName = "retailers-filter_clear-click",
                        parameters = listOf("Search", "no_results_clear_all", ""),
                    ),
                ),
            )
            assertThat(textJustification).isEqualTo(TextJustification.CENTER)
        }
        assertNoErrorMetrics()
    }

    // TODO(felix): Fix this functionality - currently the brand off header component clobbers the no results header
    @Disabled
    @Test
    fun `brands off faire header shows in addition to empty response header`() {
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(),
            brandOffFaireQueryRewritingResponse = BrandOffFaireQueryRewritingResponse(
                rawQuery = "brand",
                escapeHatchPrefix = "off",
                identifiedBrandName = "faire",
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )
        assertThat(response.showFilters).isFalse()

        val orderedComponents = response.layoutComponents!!.getComponentsInRenderedOrder()
        with(orderedComponents.getAndAssertComponent<HeaderComponent>(0)) {
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.R)
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(headerComponent!!.title!!.text).isEqualTo("off")
            assertThat(headerComponent!!.title!!.suffixCTA).isEqualTo("\"brand\"")
            assertThat(headerComponent!!.title!!.suffixCTAOnClick.single().navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&noBrandsOffFaireQuery=true&q=brand")
            assertThat(loggingData!!.componentType).isEqualTo("BRANDS_OFF_FAIRE_HEADER_COMPONENT")
            assertThat(loggingData!!.componentPosition).isEqualTo(1)
            assertThat(loggingData!!.requestId).isNotNull()
        }

        val noResultsHeader = orderedComponents.getAndAssertComponent<HeaderComponent>(1)
        with(noResultsHeader.style!!) {
            assertThat(bottomSpacing).isEqualTo(Spacing.XXXL)
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(topSpacing).isEqualTo(Spacing.XXXL)
        }
        assertThat(noResultsHeader.isRequiredForInteractivity).isTrue()
        with(noResultsHeader.headerComponent!!) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(title!!.style!!.decorator).isEqualTo(TextDecorator.EMPHASIS)
            assertThat(title!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(title!!.text).isEqualTo("No results match \"test\"")
            assertThat(subTitle!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(subTitle!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(subTitle!!.text).isEqualTo("Try searching other keywords.")
        }
        with(noResultsHeader.loggingData!!) {
            assertThat(componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
            assertThat(requestId).isNotNull()
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(mobileAndAbove).isEqualTo(Spacing.XS)
        }
        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(mobileAndAbove.map { it.componentWidth }).containsExactly(100F)

            assertThat(tabletAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(tabletAndAbove.map { it.componentWidth }).containsExactly(100F)

            assertThat(desktopAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(desktopAndAbove.map { it.componentWidth }).containsExactly(100F)

            assertThat(xLargeAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsExactly(100F)
        }
        assertThat(response.paginationData).isNull()
        assertNoErrorMetrics()
    }

    @Test
    fun `search page with filters returns an empty response`() {
        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf("abc"),
            pageNumber = 1L,
        )
        assertThat(response.showFilters).isTrue()
        val noResultsHeader = response.layoutComponents!!.components.single()
        with(noResultsHeader.style!!) {
            assertThat(bottomSpacing).isEqualTo(Spacing.XXXL)
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(topSpacing).isEqualTo(Spacing.XXXL)
        }
        assertThat(noResultsHeader.isRequiredForInteractivity).isTrue()
        with(noResultsHeader.headerComponent!!) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(title!!.style!!.decorator).isEqualTo(TextDecorator.EMPHASIS)
            assertThat(title!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(title!!.text).isEqualTo("No results match these filters")
            assertThat(subTitle!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(subTitle!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(subTitle!!.text).isEqualTo("Adjust or clear your filters to see more results.")
            assertThat(subTitle!!.suffixCTA).isEqualTo("Clear filters")
            assertThat(subTitle!!.suffixCTAOnClick).containsExactly(
                Action(clearFilter = ClearFilterAction()),
                Action(
                    logEvent = LoggingAction(
                        eventName = "retailers-filter_clear-click",
                        parameters = listOf("Search", "no_results_clear_all", ""),
                    ),
                ),
            )
        }
        with(noResultsHeader.loggingData!!) {
            assertThat(componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
            assertThat(requestId).isNotNull()
        }

        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(mobileAndAbove).isEqualTo(Spacing.XS)
        }
        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(mobileAndAbove.map { it.componentWidth }).containsExactly(100F)

            assertThat(tabletAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(tabletAndAbove.map { it.componentWidth }).containsExactly(100F)

            assertThat(desktopAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(desktopAndAbove.map { it.componentWidth }).containsExactly(100F)

            assertThat(xLargeAndAbove.map { it.componentIndex }).containsExactly(0)
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsExactly(100F)
        }
        assertThat(response.paginationData).isNull()
        assertNoErrorMetrics()
    }

    @Test
    fun `search page empty responses are localized`() {
        val fraRetailer = retailerUserTesterFactory.create(
            country = Country.FRA,
            currency = CurrencyUnit.EUR,
            language = Language.FRA,
        )
        val withoutFiltersResponse = fraRetailer.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )
        val withoutFiltersComponents = withoutFiltersResponse.layoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
        with(withoutFiltersComponents.last().headerComponent!!) {
            assertThat(title?.text).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.empty_filter_component_without_filters.title",
                    "test",
                ),
            )
            assertThat(subTitle?.text).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.empty_filter_component_without_filters.sub_title",
                ),
            )
        }

        val withFiltersResponse = fraRetailer.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf("abc"),
            pageNumber = 1L,
        )
        val withFiltersComponents = withFiltersResponse.layoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
        with(withFiltersComponents.last().headerComponent!!) {
            assertThat(title?.text).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.empty_filter_component_with_filters.title",
                ),
            )
            assertThat(subTitle?.text).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.empty_filter_component_with_filters.description",
                ),
            )
            assertThat(subTitle?.suffixCTA).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.empty_filter_component_with_filters.cta",
                ),
            )
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page sdui endpoint returns debug info`() {
        val brand = testSetupHelper.createBrand()
        val productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(productToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
            retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfo(
                retrievalDebugInfo = RetrievalDebugInfo(
                    orderedSourcesInfo = listOf(
                        RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedObjective = "source")),
                    ),
                ),
            ),
        )

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
                returnRetrievalAndRankingDebugInfo = true,
            )
                .layoutComponents!!
                .getComponentsInRenderedOrder()
                .desktopAndAbove
                .last()
                .tileWrapperComponent!!
                .tile!!
                .productWithBrandInfoTile!!
                .product!!,
        ) {
            assertThat(product!!.token).isEqualTo(productToken.id)
            assertThat(retrievalAndRankingDebugInfo!!.retrievalDebugInfo!!.selectedSource!!.namedObjective).isEqualTo("source")
        }
    }

    @Test
    fun `search page sdui endpoint returns retrieval debug info queries`() {
        val brand = testSetupHelper.createBrand()
        val productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token

        val testRetrievalQueries = listOf(
            RetrievalQuery(
                namedObjective = "test_objective",
                namedQuery = "test_query",
                rawQuery = "{\"query\": \"test\"}",
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(productToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
            retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfo(
                retrievalDebugInfo = RetrievalDebugInfo(
                    orderedSourcesInfo = listOf(
                        RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedObjective = "test_source")),
                    ),
                    queries = testRetrievalQueries,
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
            returnRetrievalAndRankingDebugInfo = true,
        )

        // Verify that retrievalDebugInfoQueries field is populated when debug info is requested
        assertThat(response.retrievalDebugInfoQueries).isNotEmpty()
        assertThat(response.retrievalDebugInfoQueries).hasSize(1)
        with(response.retrievalDebugInfoQueries.first()) {
            assertThat(namedObjective).isEqualTo("test_objective")
            assertThat(namedQuery).isEqualTo("test_query")
            assertThat(rawQuery).isEqualTo("{\"query\": \"test\"}")
        }
    }

    @Test
    fun `search page sdui endpoint returns empty retrieval debug info queries when debug info not requested`() {
        val brand = testSetupHelper.createBrand()
        val productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(productToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
            retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfo(
                retrievalDebugInfo = RetrievalDebugInfo(
                    orderedSourcesInfo = listOf(
                        RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedObjective = "test_source")),
                    ),
                    queries = listOf(
                        RetrievalQuery(
                            namedObjective = "test_objective",
                            namedQuery = "test_query",
                            rawQuery = "{\"query\": \"test\"}",
                        ),
                    ),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
            returnRetrievalAndRankingDebugInfo = false, // Debug info not requested
        )

        // Verify that retrievalDebugInfoQueries field is empty when debug info is not requested
        assertThat(response.retrievalDebugInfoQueries).isEmpty()
    }

    @Test
    fun `search page error metric`() {
        val brand = testSetupHelper.createBrand()
        val products = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        // Web request with 1-based page number, should not log error metric
        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        assertNoErrorMetrics()
        assertThat(TestErrorAppender.takeEntries()).isEmpty()

        // force android to request malformed request with 0 page number
        // should log error metric with RETRIEVAL stage
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 0L,
            )
        }

        assertThatMetric(LayoutSDUISearchPageMetric).withLabels(
            ERROR_STAGE.withValue(LayoutSDUISearchPageMetric.FormatErrorStage.RETRIEVAL),
            APP_OS.withValue(AppHeaders.MobileAppOS.ANDROID),
            APP_IDENTIFIER.withValue("com.faire.retailer"),
            PATH.withAnyValue,
        ).recordedAtLeastOneMetric()

        val expectedPaginationError = TestErrorAppender.takeEntries()
        assertThat(expectedPaginationError).hasSize(3)
        val errorMessages = expectedPaginationError.map { it.message }
        assertThat(errorMessages.filter { it == "1-based page number must be a positive number" }).hasSize(1)
        assertThat(
            errorMessages.filter { msg ->
                msg.startsWith("Layout SDUI search page: retrieval response does not match requested page size")
            },
        ).hasSize(1)

        // Non-first page empty results does not show the empty header, see [MobileAppTemplates]
        // This is by design to prevent empty message on infinite scroll UX.
        assertThat(errorMessages.filter { it.startsWith("Component unused in SDUI Layout") }).hasSize(1)
    }

    @Test
    fun `only show spell check on the first page`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        setSpellCheckProcessQueryTextResponse(rawQuery = "test", correctedQuery = "spell")
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
        )

        assertThat(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
                .aboveFilterBarLayoutComponents!!
                .getComponentsInRenderedOrder()
                .desktopAndAbove
                .getComponent<HeaderComponent>(0)
                .loggingData!!
                .componentName,
        ).isEqualTo("SPELLCHECK_HEADER_COMPONENT")

        assertThat(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 2L,
            )
                .aboveFilterBarLayoutComponents!!
                .components
                .map { it.loggingData?.componentName },
        ).doesNotContain("SPELLCHECK_HEADER_COMPONENT")
        assertNoErrorMetrics()
    }

    @Test
    fun `settingToAssignOnGridView are propagated to main grid component onView`() {
        val brands = List(2) { testSetupHelper.createBrand(initialProductCount = 0) }

        val mainProduct1 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[0].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )
        val mainProduct2 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[1].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )
        val irrelevanceProduct1 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[0].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )

        val mainProducts = listOf(mainProduct1, mainProduct2)
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { it.impressionId!! },
            irrelevantProducts = listOf(irrelevanceProduct1),
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf("SETTING_1", "SETTING_2"))

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        assertThat(
            response.mainGridProductComponents().first().onView.mapNotNull { it.assignSetting?.settingName },
        ).contains("SETTING_1", "SETTING_2")
        assertThat(
            response.mainGridProductComponents().drop(1)
                .flatMap { component -> component.onView.mapNotNull { it.assignSetting?.settingName } },
        ).doesNotContain("SETTING_1", "SETTING_2")

        assertThat(response.brandProductComponents()).isEmpty()

        assertThat(
            response.irrelevanceProductComponents().flatMap { tile ->
                tile.onView.mapNotNull { it.assignSetting?.settingName }
            },
        ).doesNotContain("SETTING_1", "SETTING_2")
    }

    @Test
    fun `settingToAssignOnGridView are propagated to no results component onView`() {
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf("SETTING_1", "SETTING_2"))
        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )
        assertThat(response.layoutComponents!!.components.last().onView.mapNotNull { it.assignSetting?.settingName })
            .contains("SETTING_1", "SETTING_2")
    }

    @Test
    fun `search page DISCOVER option-hero tile assigns preserve-hero setting on click`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val optionHeroImage = testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)
        val otherOptionImage = testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            bestImage = optionHeroImage,
            images = listOf(optionHeroImage),
        )
        val matchedOption = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            images = listOf(optionHeroImage),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            images = listOf(otherOptionImage),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                pageNumber = 1,
            )
        }

        val tileComponent = response.layoutComponents!!.components
            .first { it.tileWrapperComponent?.tile?.productTile != null }
        val tile = tileComponent.tileWrapperComponent!!.tile!!
        val productTile = tile.productTile!!

        with(productTile.product!!) {
            assertThat(selectedProductOptionToken).isEqualTo(matchedOption.token.id)
            assertThat(bestImage?.token).isEqualTo(optionHeroImage.token)
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page DISCOVER tiles have caseSizeText null and availabilityInfo set`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            unitMultiplier = 1L,
            minOrderQuantity = 1L,
            createProductOption = false,
        )
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
        )
        testSetupHelper.setProductOptionAvailableQuantity(
            productOption,
            InventoryQuantity.Quantity(2),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1,
        )

        val productTile = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile }
            .single()

        assertThat(productTile.product?.caseSizeText).isNull()
        assertThat(productTile.product?.availabilityInfo).isEqualTo("Only 2 left")

        assertNoErrorMetrics()
    }

    @Test
    fun `product token shared between main grid and brand carousel is enriched per-container without duplication`() {
        val mainGridBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchBrand = testSetupHelper.createBrand(initialProductCount = 0)

        val sharedProduct = testSetupHelper.createProductForBrand(brandToken = brandSearchBrand.token)
        val mainOnlyProduct1 = testSetupHelper.createProductForBrand(brandToken = mainGridBrand.token)
        val mainOnlyProduct2 = testSetupHelper.createProductForBrand(brandToken = mainGridBrand.token)
        val brandOnlyProduct = testSetupHelper.createProductForBrand(brandToken = brandSearchBrand.token)

        val sharedProductMainImpressionId = impressionsRecorder.generateImpressionId()
        val sharedProductBrandImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(sharedProduct.token, mainOnlyProduct1.token, mainOnlyProduct2.token),
            productImpressionIds = listOf(
                sharedProductMainImpressionId,
                impressionsRecorder.generateImpressionId(),
                impressionsRecorder.generateImpressionId(),
            ),
            brandSearchProducts = listOf(
                TestQueryProduct(token = sharedProduct.token, impressionId = sharedProductBrandImpressionId),
                TestQueryProduct(token = brandOnlyProduct.token, impressionId = impressionsRecorder.generateImpressionId()),
            ),
            suggestedBrandToken = brandSearchBrand.token,
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val mainGridTiles = response.mainGridProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }
        assertThat(mainGridTiles).hasSize(3)

        val brandCarouselTiles = response.brandProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product }
        assertThat(brandCarouselTiles).hasSize(2)
    }

    @Test
    fun `irrelevant product carousel more results text uses spell corrected query`() {
        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        setSpellCheckProcessQueryTextResponse(rawQuery = "dog treatzz", correctedQuery = "dog treats")
        searchServiceClient.overrideProductsForQuery(
            query = "dog treatzz",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
            querySpellCheckResponse = com.faire.proto.data.QuerySpellCheckResponse(
                escapeHatchPrefix = "Did you mean: ",
                spellCorrectedQuery = "dog treats",
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "dog treatzz",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val moreResultsHeader = response.layoutComponents!!.components
            .single { it.loggingData?.componentName == SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT }

        assertThat(moreResultsHeader.headerComponent!!.title!!.text)
            .isEqualTo("More results for \"dog treats\"")
    }

    @Test
    fun `irrelevant product carousel more results uses header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)
        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        setSpellCheckProcessQueryTextResponse(rawQuery = "dog treatzz", correctedQuery = "dog treats")
        searchServiceClient.overrideProductsForQuery(
            query = "dog treatzz",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
            querySpellCheckResponse = com.faire.proto.data.QuerySpellCheckResponse(
                escapeHatchPrefix = "Did you mean: ",
                spellCorrectedQuery = "dog treats",
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "dog treatzz",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val moreResultsHeader = response.layoutComponents!!.components
            .single { it.loggingData?.componentName == SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT }

        assertThat(moreResultsHeader.headerComponent).isNull()
        with(moreResultsHeader.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("More results for \"dog treats\"")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(titleSegment.decorators).isEmpty()
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(textJustification).isNull()
        }
    }

    private fun setSpellCheckProcessQueryTextResponse(rawQuery: String, correctedQuery: String) {
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = rawQuery,
                rawUserQueryText = rawQuery,
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(
                    QueryTransformationResult(
                        queryTransformationType = QueryTransformationType.NORMALIZATION_DEFAULT,
                        queryText = rawQuery,
                        language = Language.ENG.name,
                    ),
                    QueryTransformationResult(
                        queryTransformationType = QueryTransformationType.SPELL_CHECK,
                        queryText = correctedQuery,
                        language = Language.ENG.name,
                    ),
                ),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = rawQuery,
                    englishQuery = rawQuery,
                    normalizedQuery = correctedQuery,
                    normalizedRequestQuery = rawQuery,
                    normalizedUnaccentedRequestQuery = rawQuery,
                ),
            ),
        )
    }
}
