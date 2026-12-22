package com.faire.layout.actions

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.category.NavigationTreeTestFixtures
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandSearchCarouselTagSettings.BRAND_SEARCH_CAROUSEL_TAGS
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_BRAND_DETAILS_261126
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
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
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Avatar.AvatarSize
import com.faire.proto.data.AvatarUIElement
import com.faire.proto.data.BrandInformationComponent.BrandInformationComponentVariant
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.languages.Language
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.search.settings.SearchProductPageSettings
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchBrandCarouselTest {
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
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, false)
        settingsMutator.writeSingleValue(SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    fun `irrelevant product carousel title is localized`() {
        val fraRetailer = retailerUserTesterFactory.create(
            country = Country.FRA,
            currency = CurrencyUnit.EUR,
            language = Language.FRA,
        )

        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        assertThat(
            fraRetailer.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            ).layoutComponents!!.getComponentsInRenderedOrder()
                .desktopAndAbove
                .getComponent<CarouselComponent>(3)
                .carouselComponent!!
                .title!!.text,
        ).isEqualTo(
            stringTranslator.get(localeKey = FRENCH, key = "layout.server_driven_ui.irrelevant_products_carousel.title.v3"),
        )
    }

    @Test
    fun `search page products from multiple brands`() {
        val brands = List(4) { testSetupHelper.createBrand(initialProductCount = 0) }

        val overlappingToken = testSetupHelper.createProductForBrand(brandToken = brands[0].token).token
        val mainProduct1 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[1].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )
        val mainProduct2 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[2].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )
        val irrelevantProduct1 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[2].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )
        val irrelevantProduct2 = TestQueryProduct(
            token = testSetupHelper.createProductForBrand(brandToken = brands[3].token).token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )

        val mainProducts = listOf(
            TestQueryProduct(
                token = overlappingToken,
                impressionId = impressionsRecorder.generateImpressionId(),
            ),
            mainProduct1,
            mainProduct2,
        )
        val irrelevantProducts = listOf(
            irrelevantProduct1,
            irrelevantProduct2,
            TestQueryProduct(
                token = overlappingToken,
                impressionId = impressionsRecorder.generateImpressionId(),
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { it.impressionId!! },
            irrelevantProducts = irrelevantProducts,
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val orderedComponents = response.layoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
        val carouselComponent = orderedComponents.unwrapComponent<CarouselComponent>(4)
        // irrelevant product carousel component
        with(carouselComponent.tiles.map { it.productTile!! }) {
            assertThat(map { it.product!!.product!!.token }).containsExactlyElementsOf(irrelevantProducts.map { it.token.id })
            assertThat(map { it.brandInfo!!.token })
                .containsExactlyElementsOf(listOf(brands[2].token.id, brands[3].token.id, brands[0].token.id))
        }

        // product tiles
        with(
            orderedComponents.mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile },
        ) {
            assertThat(map { it.product!!.product!!.token }).containsExactlyElementsOf(mainProducts.map { it.token.id })
            assertThat(map { it.brand!!.token })
                .containsExactlyElementsOf(listOf(brands[0].token.id, brands[1].token.id, brands[2].token.id))
        }
        assertNoErrorMetrics()
    }

    @ParameterizedTest
    @ValueSource(strings = ["LOW", "MEDIUM"])
    fun `irrelevant product carousel position`(
        classificationString: String,
    ) {
        // HIGH position is tested in the pagination test
        val classification = OrganicRelevanceClassification.valueOf(classificationString)
        val brand = testSetupHelper.createBrand()
        val products = List(10) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = classification,
        )

        val layoutComponent = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).layoutComponents!!

        val orderedComponents = layoutComponent.getComponentsInRenderedOrder()

        val expectedMobileIndex = if (classification == OrganicRelevanceClassification.LOW) {
            // The LOW classification should show on row 8, but the test template only have 6 rows
            // thus it is shown at the end.
            6
        } else {
            // The MEDIUM classification should show on row 4
            4
        }

        // Control: carousel shown on all viewports including mobile; no horizontal lines on mobile or tablet
        orderedComponents.getAndAssertComponent<DividerComponent>(
            mobileIndex = null,
            tabletIndex = null,
            desktopIndex = 6,
            xLargeIndex = 6,
        )
        orderedComponents.getAndAssertComponent<CarouselComponent>(
            mobileIndex = expectedMobileIndex,
            tabletIndex = 6,
            desktopIndex = 7,
            xLargeIndex = 7,
        )
        orderedComponents.getAndAssertComponent<DividerComponent>(
            mobileIndex = null,
            tabletIndex = null,
            desktopIndex = 8,
            xLargeIndex = 8,
        )
    }
    @Test
    fun `suggested brand carousel renderable tiles hide brand info`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)

        val brand1 = testSetupHelper.createBrand(initialProductCount = 0)
        val brand2 = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand1.token) }
        val brandSearchProducts = List(2) {
            testSetupHelper.createProductForBrand(
                brandToken = brand2.token,
                unitMultiplier = 6L,
            )
        }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val renderableTiles = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.components
            .filter { it.loggingData?.componentName == "SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS" }
            .mapNotNull { it.tileWrapperComponent?.tile?.renderableProductTile }

        assertThat(renderableTiles).hasSize(2)
        assertThat(renderableTiles).allSatisfy { tile ->
            with(tile) {
                assertThat(brandInfo).isNull()
                assertThat(productInfo!!.name).isNotNull()
                assertThat(productInfo!!.price).isNotNull()
                assertThat(productInfo!!.infoLines.map { it.text }).contains("Case of 6")
            }
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `mobile show all button populates SDUIButton and legacy ButtonElement`() {
        val buttonComponent = getSuggestedBrandMobileShowAllButtonComponent()

        with(buttonComponent) {
            assertThat(button).isNotNull()
            assertThat(button!!.button!!.label).isEqualTo("Shop all 2 products")
            assertThat(buttonElement!!.text).isEqualTo("Shop all 2 products")
        }
    }

    @Test
    fun `brand search click events on mobile apps`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(),
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        // Test Android
        val androidResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // Verify Android click events
        val androidTile = androidResponse.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder().mobileAndAbove
            .first { component -> component.tileWrapperComponent?.tile?.productTile != null }
            .tileWrapperComponent!!.tile!!

        assertThat(androidTile.onClick).hasSize(2)
        with(androidTile.onClick[1].logEvent!!) {
            assertThat(eventName).isEqualTo("search-product_carousel-click")
            assertThat(parameters).hasSize(3)
            assertThat(parameters[0]).isEqualTo("android_brand_search_carousel")
            assertThat(parameters[1]).isNotEmpty() // requestId
            assertThat(parameters[2]).isEqualTo(brandSearchProducts[0].token.id)
        }

        // Test iOS
        val iosResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // Verify iOS click events
        val iosTile = iosResponse.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder().mobileAndAbove
            .first { it.tileWrapperComponent?.tile?.productTile != null }
            .tileWrapperComponent!!.tile!!

        assertThat(iosTile.onClick).hasSize(2)
        // Verify navigation action
        assertThat(iosTile.onClick[0].navigate!!.link).contains("/product/${brandSearchProducts[0].token.id}")
        // Verify logging action
        with(iosTile.onClick[1].logEvent!!) {
            assertThat(eventName).isEqualTo("search-product_carousel-click")
            assertThat(parameters).hasSize(3)
            assertThat(parameters[0]).isEqualTo("ios_brand_search_carousel")
            assertThat(parameters[1]).isNotEmpty() // requestId
            assertThat(parameters[2]).isEqualTo(brandSearchProducts[0].token.id)
        }
    }

    @Test
    fun `brand search with BrandInformationComponent feature toggle enabled`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        settingsMutator.writeSingleValue(
            BRAND_SEARCH_CAROUSEL_TAGS,
            mapOf(brand.token.id to "Test distributor"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val aboveFilterBarComponents = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!
        // Should have a BrandInformationComponent instead of the legacy HeaderComponents
        val brandHeaderComponent = aboveFilterBarComponents.getComponentsInRenderedOrder().desktopAndAbove
            .first { it.brandInformationComponent != null }

        with(brandHeaderComponent) {
            // Verify it's a BrandInformationComponent with COMPACT_HEADER variant and visible on all platforms
            assertThat(brandInformationComponent!!.variant).isEqualTo(BrandInformationComponentVariant.COMPACT_HEADER)
            assertThat(viewports).containsExactlyInAnyOrder(
                WebClientSize.MOBILE,
                WebClientSize.TABLET,
                WebClientSize.DESKTOP,
                WebClientSize.XLARGE_DESKTOP,
            )

            // Verify brand name view has responsive text elements
            assertThat(brandInformationComponent!!.brandNameView!!.mobileAndAbove!!.text).isEqualTo(brand.name)
            assertThat(brandInformationComponent!!.brandNameView!!.mobileAndAbove!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(brandInformationComponent!!.brandNameView!!.tabletAndAbove!!.text).isEqualTo(brand.name)
            assertThat(brandInformationComponent!!.brandNameView!!.tabletAndAbove!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)

            // Verify avatar field is populated (not the deprecated brandAvatar)
            assertThat(brandInformationComponent!!.avatar).isNotNull()
            assertThat(brandInformationComponent!!.brandAvatar).isNull()

            // Verify top shop styling (border color and trophy icon)
            val avatarElement = brandInformationComponent!!.avatar!!.avatarUIElement!!
            assertThat(avatarElement.size).isEqualTo(AvatarUIElement.AvatarSize.Small)
            assertThat(avatarElement.borderColor).isEqualTo(ColorTokenKey.TOP_SHOP_SHADE_GREEN)
            assertThat(avatarElement.iconName!!.type).isEqualTo(FaireIcon.Type.TROPHY_ICON_SECONDARY)
            assertThat(avatarElement.iconPosition).isEqualTo(AvatarUIElement.IconPosition.BOTTOM_RIGHT)

            // Verify onClick actions
            assertThat(brandInformationComponent!!.onClick).hasSize(2)
            assertThat(brandInformationComponent!!.onClick[0].navigate!!.link).isEqualTo("/brand/${brand.token}?refS=test")
            assertThat(brandInformationComponent!!.onClick[1].logEvent!!.eventName).isEqualTo("search-product_carousel_brand-click")

            // Verify brand metadata
            val brandMetadata = brandInformationComponent!!.brandMetadata!!
            assertThat(brandMetadata.brandToken).isEqualTo(brand.token.id)
            assertThat(brandMetadata.brandNameString).isEqualTo(brand.name)
            assertThat(brandMetadata.brandImageUrl).isNotNull()

            // Verify distributor tag text from settings
            assertThat(brandInformationComponent!!.distributorTagText).isEqualTo("Test distributor")

            // Verify logging and styling
            assertThat(isRequiredForInteractivity).isTrue()
            assertThat(loggingData!!.componentName).isEqualTo("SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT")
            assertThat(onView.single().logEvent!!.eventName).isEqualTo("search-product_carousel-view")
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.R)
            assertThat(style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.R)
            assertThat(style!!.responsiveTopSpacing!!.tabletAndAbove).isEqualTo(Spacing.XXL)
        }

        // Verify no legacy HeaderComponents are present for brand header
        assertThat(aboveFilterBarComponents.components).noneMatch { component ->
            component.headerComponent != null && component.loggingData!!.componentName!!.contains("header")
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `brand search BrandInformationComponent without top shop styling`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = false)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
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

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            ).aboveFilterBarLayoutComponents!!,
        ) {
            val brandHeaderComponent = getComponentsInRenderedOrder().desktopAndAbove.first { it.brandInformationComponent != null }

            val avatarElement = brandHeaderComponent.brandInformationComponent!!.avatar!!.avatarUIElement!!
            // Verify no top shop styling when brand is not a top shop
            assertThat(avatarElement.borderColor).isNull()
            assertThat(avatarElement.iconName).isNull()
        }
    }

    @Test
    fun `show brand search on empty results`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(),
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            ),
        ) {
            assertThat(aboveFilterBarLayoutComponents!!.components.map { it.loggingData!!.componentName })
                .contains("SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS")
            assertThat(layoutComponents!!.components).isEmpty()
            // When brand search is present but no main results and no filters, showFilters should be false
            assertThat(showFilters).isFalse()
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `show brand search on empty results with filters applied`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf("category:test"),
            productTokens = listOf(),
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf("category:test"),
                pageNumber = 1L,
            ),
        ) {
            assertThat(aboveFilterBarLayoutComponents!!.components.map { it.loggingData!!.componentName })
                .contains("SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS")
            assertThat(layoutComponents!!.components).isEmpty()
            // When brand search is present but no main results with filters applied, showFilters should be true
            assertThat(showFilters).isTrue()
        }
        assertNoErrorMetrics()
    }

    private fun getSuggestedBrandMobileShowAllButtonComponent(): com.faire.proto.data.ButtonComponent {
        return getSuggestedBrandAboveFilterBarComponents()
            .getComponentsInRenderedOrder()
            .mobileAndAbove
            .getComponent<com.faire.proto.data.ButtonComponent>(3)
            .buttonComponent!!
    }

    private fun getSuggestedBrandAboveFilterBarComponents(brandProductCount: Int = 2): LayoutComponents {
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = com.faire.proto.data.NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = "test",
            displayName = "Test Hub",
            urlId = "test",
            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.maxLayoutNumber() + 1,
            filters = setOf(),
            redirectKeywords = setOf("test"),
        ).token

        val brand1 = testSetupHelper.createBrand(initialProductCount = 0)
        val brand2 = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand1.token) }
        val brandSearchProducts = List(brandProductCount) {
            testSetupHelper.createProductForBrand(brandToken = brand2.token)
        }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        return retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!
    }

    @Test
    fun `tablet and above show all tile is not sent`() {
        val components = getSuggestedBrandAboveFilterBarComponents()

        assertThat(components.components).noneMatch { it.isShowAllTile() }
        assertThat(components.getComponentsInRenderedOrder().tabletAndAbove).noneMatch { it.isShowAllTile() }
        assertThat(components.getComponentsInRenderedOrder().tabletAndAbove).isNotEmpty()
        assertNoErrorMetrics()
    }

    @Test
    fun `brand tiles fill every tablet and above slot`() {
        val ordered = getSuggestedBrandAboveFilterBarComponents(brandProductCount = 12).getComponentsInRenderedOrder()

        assertThat(ordered.tabletAndAbove.filter { it.isBrandProductTile() }).hasSize(8)
        assertThat(ordered.desktopAndAbove.filter { it.isBrandProductTile() }).hasSize(10)
        assertThat(ordered.xLargeAndAbove.filter { it.isBrandProductTile() }).hasSize(12)
        assertThat(ordered.mobileAndAbove.filter { it.isBrandProductTile() }).hasSize(6)
        assertNoErrorMetrics()
    }

    @Test
    fun `mobile show all button is sent`() {
        val buttonComponent = getSuggestedBrandMobileShowAllButtonComponent()

        assertThat(buttonComponent.button!!.button!!.label).isEqualTo("Shop all 2 products")
    }

    private fun Component.isShowAllTile(): Boolean = tileWrapperComponent?.tile?.buttonTile != null

    private fun Component.isBrandProductTile(): Boolean =
        loggingData?.componentName == "SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS"

    @Test
    fun `suggested brand more results uses header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)

        val brand1 = testSetupHelper.createBrand(initialProductCount = 0)
        val brand2 = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand1.token) }
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand2.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )

        val moreResultsHeader = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).aboveFilterBarLayoutComponents!!.components
            .single {
                it.loggingData?.componentName == "search_brand_component_general" &&
                    it.headerCommunityComponent != null
            }

        assertThat(moreResultsHeader.headerComponent).isNull()
        assertThat(moreResultsHeader.isRequiredForInteractivity).isFalse()
        with(moreResultsHeader.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("More results")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(titleSegment.decorators).isEmpty()
            assertThat(title!!.textJustification).isNull()
            assertThat(subtitle).isNull()
            assertThat(textJustification).isNull()
        }
    }
}
