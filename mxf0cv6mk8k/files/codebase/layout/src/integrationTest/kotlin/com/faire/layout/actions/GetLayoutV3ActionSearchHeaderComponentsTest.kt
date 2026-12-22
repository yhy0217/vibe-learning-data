package com.faire.layout.actions

import com.faire.address.Country
import com.faire.category.NavigationTreeTestFixtures
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_BRAND_DETAILS_261126
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.OrderedComponents.Companion.componentWidth
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponent
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.unwrapComponent
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.ExplicitLocaleStringTranslator
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.BrandInformationComponent.BrandInformationComponentVariant
import com.faire.proto.data.BrandOffFaireQueryRewritingResponse
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.NavigationTreeNode.NodeContentType
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.QuerySpellCheckResponse
import com.faire.proto.data.QueryTransformationResult
import com.faire.proto.data.QueryTransformationResult.QueryTransformationType
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator.EMPHASIS
import com.faire.proto.data.TextElement.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.languages.Language
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.settings.SettingsMutator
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
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchHeaderComponentsTest {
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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, false)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
    }

    @Test
    fun `search page show header components`() {
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NodeContentType.PRODUCT,
            pathIdentifier = "test",
            displayName = "Test Hub",
            urlId = "test",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
        ).token

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val categoryRecommendationLayout = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!
        val categoryRecommendationComponents = categoryRecommendationLayout.getComponentsInRenderedOrder()
        with(categoryRecommendationComponents.getAndAssertComponent<HeaderComponent>(0)) {
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.L)
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(headerComponent!!.title!!.style!!.decorator).isEqualTo(TextDecorator.EMPHASIS)
            assertThat(headerComponent!!.title!!.text).isEqualTo("Looking for Test Hub?")
            assertThat(headerComponent!!.title!!.suffixCTA).isEqualTo("Shop Our Collection")
            assertThat(headerComponent!!.title!!.suffixCTAOnClick.single().navigate!!.link).isEqualTo("/category/test")
            assertThat(loggingData!!.componentName).isEqualTo("CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT")
            assertThat(loggingData!!.componentPosition).isEqualTo(1)
            assertThat(loggingData!!.requestId).isNotNull()
        }
        with(categoryRecommendationLayout.layout!!.flowLayout!!) {
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        }
        categoryRecommendationComponents.assertComponentWidths(
            mobile = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
            tablet = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
            desktop = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
            xLarge = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
        )

        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = "test",
                rawQueryLanguage = Language.ENG.name,
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = "test",
                    englishQuery = "test",
                    normalizedQuery = "spell",
                    normalizedRequestQuery = "test",
                    normalizedUnaccentedRequestQuery = "test",
                ),
                queryTransformationResults = listOf(
                    QueryTransformationResult(
                        queryTransformationType = QueryTransformationType.NORMALIZATION_DEFAULT,
                        queryText = "test",
                        language = Language.ENG.name,
                    ),
                    QueryTransformationResult(
                        queryTransformationType = QueryTransformationType.QUERY_REWRITE,
                        queryText = "spell",
                        language = Language.ENG.name,
                    ),
                ),
            ),
        )
        retailerUser = retailerUserTesterFactory.create()
        // prioritize spell check response over matched category
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
        )

        val spellCheckLayout = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!
        val spellCheckComponents = spellCheckLayout.getComponentsInRenderedOrder()
        // headerComponentDesktopAndAbove
        with(spellCheckComponents.desktopAndAbove.getComponent<HeaderComponent>(0)) {
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.R)
            assertThat(viewports).containsExactlyInAnyOrder(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.DISPLAY_S_SERIF)
            assertThat(headerComponent!!.title!!.text).isEqualTo("Showing results for spell")
            assertThat(loggingData!!.componentName).isEqualTo("SPELLCHECK_HEADER_COMPONENT")
            assertThat(loggingData!!.componentPosition).isEqualTo(1)
            assertThat(loggingData!!.requestId).isNotNull()
        }

        // headerComponentTabletAndBelow
        with(spellCheckComponents.tabletAndAbove.getComponent<HeaderComponent>(0)) {
            assertThat(headerComponent!!.title!!.text).isEqualTo("Showing results for spell")
            assertThat(loggingData!!.componentName).isEqualTo("SPELLCHECK_HEADER_COMPONENT")
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.R)
            assertThat(viewports).containsExactlyInAnyOrder(WebClientSize.MOBILE, WebClientSize.TABLET)
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(loggingData!!.componentPosition).isEqualTo(1)
            assertThat(loggingData!!.requestId).isNotNull()
        }

        // subheaderHeaderComponent
        with(spellCheckComponents.getAndAssertComponent<HeaderComponent>(1)) {
            assertThat(onView.single().logEvent!!.eventName).isEqualTo("search-spellcheckqueryview-view")
            assertThat(onView.single().logEvent!!.parameters[0]).isEqualTo("spell")
            assertThat(onView.single().logEvent!!.parameters[1]).isEqualTo("test")
            assertThat(onView.single().logEvent!!.parameters[2]).isNotEmpty()
            assertThat(onView.single().logEvent!!.parameters[3]).isEqualTo("QUERY_REWRITE")
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(headerComponent!!.title!!.text).isEqualTo("Search instead for test")
            assertThat(headerComponent!!.onClick[0].navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&q=test")
            assertThat(headerComponent!!.onClick[1].logEvent!!.eventName)
                .isEqualTo("search-spellcheckqueryclick-click")
            assertThat(headerComponent!!.onClick[1].logEvent!!.parameters[0]).isEqualTo("spell")
            assertThat(headerComponent!!.onClick[1].logEvent!!.parameters[1]).isEqualTo("test")
            assertThat(headerComponent!!.onClick[1].logEvent!!.parameters[2]).isNotNull()
            assertThat(headerComponent!!.onClick[1].logEvent!!.parameters[3]).isEqualTo("QUERY_REWRITE")
            assertThat(loggingData!!.componentName).isEqualTo("SPELLCHECK_SUBHEADER_COMPONENT")
            assertThat(loggingData!!.componentPosition).isEqualTo(1)
            assertThat(loggingData!!.requestId).isNotNull()
        }
        with(spellCheckLayout.layout!!.flowLayout!!) {
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        }
        spellCheckComponents.assertComponentWidths(
            mobile = listOf(
                componentWidth<HeaderComponent>(100F), // headerComponentTabletAndBelow
                componentWidth<HeaderComponent>(100F), // subheaderHeaderComponent
            ),
            tablet = listOf(
                componentWidth<HeaderComponent>(100F), // headerComponentTabletAndBelow
                componentWidth<HeaderComponent>(100F), // subheaderHeaderComponent
            ),
            desktop = listOf(
                componentWidth<HeaderComponent>(100F), // headerComponentDesktopAndAbove
                componentWidth<HeaderComponent>(100F), // subheaderHeaderComponent
            ),
            xLarge = listOf(
                componentWidth<HeaderComponent>(100F), // headerComponentDesktopAndAbove
                componentWidth<HeaderComponent>(100F), // subheaderHeaderComponent
            ),
        )

        // only show sub header component if brand search exists
        val brand2 = testSetupHelper.createBrand(name = "spell", initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand2.token) }
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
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
                .getComponent<HeaderComponent>(5)
                .loggingData!!
                .componentName,
        ).isEqualTo("SPELLCHECK_SUBHEADER_COMPONENT")

        // prioritize brand off Faire over spell check
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
            brandOffFaireQueryRewritingResponse = BrandOffFaireQueryRewritingResponse(
                rawQuery = "brand",
                escapeHatchPrefix = "off",
                identifiedBrandName = "faire",
            ),
        )

        val brandsOffFaireLayout = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!
        val brandsOffFaireComponents = brandsOffFaireLayout.getComponentsInRenderedOrder()
        with(brandsOffFaireComponents.getAndAssertComponent<HeaderComponent>(0)) {
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.R)
            assertThat(style!!.horizontalSpacing).isEqualTo(Spacing.SPACING_NONE)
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
        with(brandsOffFaireLayout.layout!!.flowLayout!!) {
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        }
        brandsOffFaireComponents.assertComponentWidths(
            mobile = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
            tablet = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
            desktop = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
            xLarge = listOf(
                componentWidth<HeaderComponent>(100F),
            ),
        )
        assertNoErrorMetrics()
    }

    @Test
    fun `search page escape disables spell check and query rewrite`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
            doQuerySpellCheck = false,
        )

        with(searchServiceClient.getProcessQueryTextRequest()!!) {
            assertThat(query).isEqualTo("test")
            assertThat(doQuerySpellCheck).isFalse()
            assertThat(disableQueryRewrite).isTrue()
        }
    }

    @Test
    fun `search page category recommendation uses header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)

        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NodeContentType.PRODUCT,
            pathIdentifier = "test",
            displayName = "Test Hub",
            urlId = "test",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
        )

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val component = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
            .getAndAssertComponent<HeaderCommunityComponent>(0)

        assertThat(component.headerComponent).isNull()
        with(component.loggingData!!) {
            assertThat(componentName).isEqualTo("CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
        }
        with(component.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Looking for Test Hub?")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(titleSegment.decorators).containsExactly(EMPHASIS)
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(subtitleActionLabel).isEqualTo("Shop Our Collection")
            assertThat(subtitleActionOnClick.single().navigate!!.link).isEqualTo("/category/test")
            assertThat(textJustification).isNull()
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page spellcheck headers use header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.setSpellCheckProcessQueryTextResponse(rawQuery = "test", correctedQuery = "spell")
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
        )

        val orderedComponents = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()

        val desktopHeader = orderedComponents.desktopAndAbove.getComponent<HeaderCommunityComponent>(0)
        assertThat(desktopHeader.headerComponent).isNull()
        assertThat(desktopHeader.viewports).containsExactlyInAnyOrder(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        with(desktopHeader.loggingData!!) {
            assertThat(componentName).isEqualTo("SPELLCHECK_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
        }
        with(desktopHeader.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Showing results for spell")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.DISPLAY_S_SERIF)
            assertThat(titleSegment.decorators).isEmpty()
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(subtitleActionLabel).isEqualTo("Search instead for test")
            assertThat(subtitleActionOnClick[0].navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&q=test")
            assertThat(subtitleActionOnClick[1].logEvent!!.eventName)
                .isEqualTo("search-spellcheckqueryclick-click")
            assertThat(subtitleActionOnClick[1].logEvent!!.parameters[0]).isEqualTo("spell")
            assertThat(subtitleActionOnClick[1].logEvent!!.parameters[1]).isEqualTo("test")
            assertThat(subtitleActionOnClick[1].logEvent!!.parameters[2]).isNotNull()
            assertThat(textJustification).isNull()
        }
        assertThat(desktopHeader.onView.single().logEvent!!.eventName).isEqualTo("search-spellcheckqueryview-view")

        val tabletHeader = orderedComponents.tabletAndAbove.getComponent<HeaderCommunityComponent>(0)
        assertThat(tabletHeader.headerComponent).isNull()
        assertThat(tabletHeader.viewports).containsExactlyInAnyOrder(WebClientSize.MOBILE, WebClientSize.TABLET)
        with(tabletHeader.loggingData!!) {
            assertThat(componentName).isEqualTo("SPELLCHECK_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
        }
        with(tabletHeader.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Showing results for spell")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(titleSegment.decorators).isEmpty()
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(subtitleActionLabel).isEqualTo("Search instead for test")
            assertThat(subtitleActionOnClick[0].navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&q=test")
            assertThat(textJustification).isNull()
        }
        assertThat(orderedComponents.desktopAndAbove).noneMatch {
            it.loggingData?.componentName == "SPELLCHECK_SUBHEADER_COMPONENT"
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page brand search spellcheck uses combined header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val brandSearchBrand = testSetupHelper.createBrand(name = "spell", initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brandSearchBrand.token) }

        searchServiceClient.setSpellCheckProcessQueryTextResponse(rawQuery = "test", correctedQuery = "spell")
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val orderedComponents = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()

        val desktopHeader = orderedComponents.desktopAndAbove.single {
            it.loggingData?.componentName == "SPELLCHECK_HEADER_COMPONENT"
        }
        assertThat(desktopHeader.headerComponent).isNull()
        assertThat(desktopHeader.onView.single().logEvent!!.eventName).isEqualTo("search-spellcheckqueryview-view")
        with(desktopHeader.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Showing results for spell")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.DISPLAY_S_SERIF)
            assertThat(titleSegment.decorators).isEmpty()
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(subtitleActionLabel).isEqualTo("Search instead for test")
            assertThat(subtitleActionOnClick[0].navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&q=test")
            assertThat(subtitleActionOnClick[1].logEvent!!.eventName)
                .isEqualTo("search-spellcheckqueryclick-click")
            assertThat(textJustification).isNull()
        }
        assertThat(orderedComponents.desktopAndAbove).noneMatch {
            it.loggingData?.componentName == "SPELLCHECK_SUBHEADER_COMPONENT"
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page brands off faire uses header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
            brandOffFaireQueryRewritingResponse = BrandOffFaireQueryRewritingResponse(
                rawQuery = "brand",
                escapeHatchPrefix = "off",
                identifiedBrandName = "faire",
            ),
        )

        val component = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
            .getAndAssertComponent<HeaderCommunityComponent>(0)

        assertThat(component.headerComponent).isNull()
        with(component.loggingData!!) {
            assertThat(componentType).isEqualTo("BRANDS_OFF_FAIRE_HEADER_COMPONENT")
            assertThat(componentPosition).isEqualTo(1)
        }
        with(component.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("off")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(titleSegment.decorators).isEmpty()
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(subtitleActionLabel).isEqualTo("\"brand\"")
            assertThat(subtitleActionOnClick.single().navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&noBrandsOffFaireQuery=true&q=brand")
            assertThat(textJustification).isNull()
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `spell check header is localized`() {
        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.setSpellCheckProcessQueryTextResponse(rawQuery = "test", correctedQuery = "spell")
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
        )

        val fraRetailer = retailerUserTesterFactory.create(
            country = Country.FRA,
            currency = CurrencyUnit.EUR,
            language = Language.FRA,
        )
        val escapeHatchText = stringTranslator.get(
            localeKey = FRENCH,
            key = "layout.server_driven_ui.spell_check.escape_hatch_prefix",
        ) + " test"

        val orderedComponents = fraRetailer.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
        // headerComponentDesktopAndAbove
        with(orderedComponents.desktopAndAbove.unwrapComponent<HeaderComponent>(0)) {
            assertThat(title!!.text).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.spell_check.text",
                    "spell",
                ),
            )
        }

        // headerComponentTabletAndBelow
        with(orderedComponents.tabletAndAbove.unwrapComponent<HeaderComponent>(0)) {
            assertThat(title!!.text).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.server_driven_ui.spell_check.text",
                    "spell",
                ),
            )
        }

        // subheaderHeaderComponent
        with(orderedComponents.getAndAssertComponent<HeaderComponent>(1).headerComponent!!) {
            assertThat(title!!.text).isEqualTo(escapeHatchText)
            assertThat(onClick[0].navigate!!.link)
                .isEqualTo("/search?doQuerySpellCheck=false&q=test")
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `brand search header has horizontalSpacing R when grid immersion is enabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val components = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.components
        // Find the BrandInformationComponent
        val brandHeaderComponent = components.first { it.brandInformationComponent != null }

        with(brandHeaderComponent) {
            assertThat(brandInformationComponent!!.variant).isEqualTo(BrandInformationComponentVariant.COMPACT_HEADER)
            assertThat(style!!.horizontalSpacing).isEqualTo(Spacing.R)
            assertThat(loggingData!!.componentName).isEqualTo("SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT")
        }

        // Check product tile components also have correct horizontal spacing
        val productTiles = components.filter { it.tileWrapperComponent?.tile?.productTile != null }
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.style?.horizontalSpacing).isEqualTo(Spacing.SPACING_NONE)
        }

        // Check button components have correct horizontal spacing
        val buttons = components.filter { it.buttonComponent != null }
        assertThat(buttons).isNotEmpty().allSatisfy { button ->
            assertThat(button.style?.horizontalSpacing).isEqualTo(Spacing.R)
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `brand search header has no horizontalSpacing when grid immersion is disabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val components = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.components
        // Find the BrandInformationComponent
        val brandHeaderComponent = components.first { it.brandInformationComponent != null }

        with(brandHeaderComponent) {
            assertThat(brandInformationComponent!!.variant).isEqualTo(BrandInformationComponentVariant.COMPACT_HEADER)
            val spacing = style?.horizontalSpacing
            assertThat(spacing == null || spacing == Spacing.SPACING_NONE).isTrue()
            assertThat(loggingData!!.componentName).isEqualTo("SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT")
        }

        // Check product tile components have no horizontal spacing
        val productTiles = components.filter { it.tileWrapperComponent != null }
        assertThat(productTiles).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.style?.horizontalSpacing).isIn(null, Spacing.SPACING_NONE)
        }

        // Check button components have no horizontal spacing
        val buttons = components.filter { it.buttonComponent != null }
        assertThat(buttons).isNotEmpty().allSatisfy { button ->
            assertThat(button.style?.horizontalSpacing).isIn(null, Spacing.SPACING_NONE)
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `spellcheck header components have horizontalSpacing R when grid immersion is enabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.setSpellCheckProcessQueryTextResponse(rawQuery = "test", correctedQuery = "spell")
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
        )

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            ).aboveFilterBarLayoutComponents!!.components,
        ) {
            // All spell check header components should have horizontalSpacing = R
            val spellcheckComponents = filter { component ->
                component.loggingData?.componentName?.contains("SPELLCHECK") == true
            }

            assertThat(spellcheckComponents).hasSizeGreaterThan(0)
            for (component in spellcheckComponents) {
                assertThat(component.style?.horizontalSpacing).isEqualTo(Spacing.R)
            }
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `spellcheck header components have no horizontalSpacing when grid immersion is disabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.setSpellCheckProcessQueryTextResponse(rawQuery = "test", correctedQuery = "spell")
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(escapeHatchPrefix = "escape", spellCorrectedQuery = "spell"),
        )

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            ).aboveFilterBarLayoutComponents!!.components,
        ) {
            // All spell check header components should have no horizontalSpacing
            val spellcheckComponents = filter { component ->
                component.loggingData?.componentName?.contains("SPELLCHECK") == true
            }

            assertThat(spellcheckComponents).hasSizeGreaterThan(0)
            for (component in spellcheckComponents) {
                val spacing = component.style?.horizontalSpacing
                assertThat(spacing == null || spacing == Spacing.SPACING_NONE).isTrue()
            }
        }
        assertNoErrorMetrics()
    }
}
