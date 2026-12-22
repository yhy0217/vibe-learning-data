package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutServiceSetting.LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.general_components.BrandDetailsComponentResolver
import com.faire.layout.recommendations.sdui.RecommendationSubtitle
import com.faire.layout.recommendations.sdui.RecommendationSubtitleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.BrandInfoSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandDetailsComponentFactory.LayoutSpec
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val EXPLANATION = "Popular with stores that bought this item"
private val ASSIGN_ACTION = Action(assignSetting = AssignSettingAction(settingName = "PDP_REC_SUBTITLES_261105"))
private val VIEW_EVENT = Action(assignSetting = AssignSettingAction(settingName = "VIEW"))
private val EXPLANATION_STYLE = ProductPageGridSubtitleStyleResolver.Style(
    type = TextStyleType.LABEL,
    color = ColorTokenKey.CORE_TEXT_SECONDARY,
)

private val MOBILE_INFO_HIERARCHY_COMPONENT_STYLE = Component.ComponentStyle(
    topSpacing = Spacing.SPACING_NONE,
    bottomSpacing = Spacing.SPACING_NONE,
    horizontalSpacing = Spacing.R,
)
private val INFO_HIERARCHY_HEADER = Component(id = "info-hierarchy", headerComponent = HeaderComponent())
private val BRAND_DETAILS_HEADER = Component(
    id = "brand-details",
    brandDetailsComponent = SDUIBrandDetailsComponentFactory.buildBrandDetailsComponent(
        brandName = "Test Brand",
        layout = LayoutSpec.LayoutTitle(primaryBrandInfo = listOf(BrandInfoSpec.TopShop(onClick = listOf()))),
        onClick = listOf(VIEW_EVENT),
    ),
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopBrandHeaderSduiProducerRecommenderTest {
    private val productPageMoreFromBrandHeaderElementProvider = mockk<ProductPageMoreFromBrandHeaderElementProvider>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val settings = mockk<Settings>()
    private val recommendationSubtitleResolver = mockk<RecommendationSubtitleResolver> {
        every { resolve(any(), any()) } returns RecommendationSubtitle(text = null, onView = listOf())
    }
    private val stringTranslator = mockk<StringTranslator>()
    private val layoutPlanProvider = mockk<MiniShopLayoutPlanProvider>()
    private val gridSubtitleStyleResolver = mockk<ProductPageGridSubtitleStyleResolver>()
    private val brandDetailsComponentResolver = mockk<BrandDetailsComponentResolver> {
        every { shouldUseBrandDetailsComponent(any(), any()) } returns false
    }

    private val recommender = ProductPageMiniShopBrandHeaderSduiProducerRecommender(
        productPageMoreFromBrandHeaderElementProvider = productPageMoreFromBrandHeaderElementProvider,
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
        recommendationSubtitleResolver = recommendationSubtitleResolver,
        stringTranslator = stringTranslator,
        layoutPlanProvider = layoutPlanProvider,
        gridSubtitleStyleResolver = gridSubtitleStyleResolver,
        brandDetailsComponentResolver = brandDetailsComponentResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    private fun originalComponent(): Component = Component(
        headerComponent = HeaderComponent(
            title = TextElement(
                text = "Shop more from Brand",
                style = TextElement.TextElementStyle(
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                ),
            ),
        ),
    )

    private fun stubMigration(enabled: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714)
        } returns enabled
    }

    private fun stubRedesign(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns enabled
    }

    private fun stubIsMobileApp(isMobileApp: Boolean) {
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.isMobileApp } returns isMobileApp
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
    }

    private fun stubProvider(isMobileApp: Boolean, providerReturnsComponent: Boolean = true) {
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = isMobileApp,
                viewports = any(),
            )
        } returns if (providerReturnsComponent) originalComponent() else null
    }

    private fun newContext(
        retailerToken: Token<RETAILER>? = this.retailerToken,
        brandToken: Token<BRAND>? = this.brandToken,
        brand: LayoutBrand? = brandToken?.let { LayoutBrand(token = it.id) },
        productToken: Token<PRODUCT>? = this.productToken,
        request: Message<*, *>? = ProductPageLayoutRequest(isSDUI = true),
        requestId: String? = "req-default",
        isMobileApp: Boolean = false,
    ): LayoutCompilerContext {
        val context = TestPdpLayoutCompilerContext(sessionRetailerToken = retailerToken)
        context.setBrand(brand)
        context.setRequest(request)
        if (productToken != null) context.setIdentifier(productToken.id)
        if (requestId != null) context.setRequestId(requestId)
        context.setPlatform(if (isMobileApp) LayoutElement.Platform.APP else LayoutElement.Platform.WEB)
        return context
    }

    private class TestPdpLayoutCompilerContext(
        sessionRetailerToken: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            sessionRetailerToken?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData
    }

    @ParameterizedTest
    @EnumSource(MiniShopExposureCase::class)
    fun `produces carries Buy Mode treatment onto header data`(case: MiniShopExposureCase) {
        stubMigration(true)
        stubRedesign(true)
        stubIsMobileApp(false)
        val data = recommender.produces(newContext(), case.treatment) as ProductPageMiniShopBrandHeaderSduiData

        assertThat(data.buyModeTreatment).isEqualTo(case.treatment)
    }

    @Test
    fun `produces returns null when migration setting is off`() {
        stubMigration(false)

        assertThat(recommender.produces(newContext(), buyModeTreatment = null)).isNull()
    }

    @Test
    fun `produces returns null when retailer session is missing`() {
        stubMigration(true)

        assertThat(recommender.produces(newContext(retailerToken = null), buyModeTreatment = null)).isNull()
    }

    @Test
    fun `produces returns null when request is not a ProductPageLayoutRequest`() {
        stubMigration(true)

        assertThat(recommender.produces(newContext(request = mockk(relaxed = true)), buyModeTreatment = null)).isNull()
    }

    @Test
    fun `produces returns null when brand is missing from context`() {
        stubMigration(true)

        assertThat(recommender.produces(newContext(brandToken = null), buyModeTreatment = null)).isNull()
    }

    @Test
    fun `produces returns null when identifier-based productToken is missing`() {
        stubMigration(true)

        assertThat(recommender.produces(newContext(productToken = null), buyModeTreatment = null)).isNull()
    }

    @Test
    fun `produces returns null when request id is missing`() {
        stubMigration(true)

        assertThat(recommender.produces(newContext(requestId = null), buyModeTreatment = null)).isNull()
    }

    @Test
    fun `produces resolves brand, product, request and mobile-app fields`() {
        stubMigration(true)
        stubRedesign(false)
        stubIsMobileApp(true)

        val data = recommender.produces(newContext(isMobileApp = true), buyModeTreatment = null)
            as ProductPageMiniShopBrandHeaderSduiData

        assertThat(data.brandToken).isEqualTo(brandToken)
        assertThat(data.productToken).isEqualTo(productToken)
        assertThat(data.requestId).isEqualTo("req-default")
        assertThat(data.isMobileApp).isTrue()
        assertThat(data.pdpRedesignEnabled).isFalse()
    }

    @Test
    fun `produces enables the redesign for mobile apps when the setting is on`() {
        stubMigration(true)
        stubRedesign(true)
        stubIsMobileApp(true)

        val data = recommender.produces(newContext(isMobileApp = true), buyModeTreatment = null)
            as ProductPageMiniShopBrandHeaderSduiData

        assertThat(data.pdpRedesignEnabled).isTrue()
    }

    @Test
    fun `produces enables the redesign on desktop when the setting is on`() {
        stubMigration(true)
        stubRedesign(true)
        stubIsMobileApp(false)

        val data = recommender.produces(newContext(isMobileApp = false), buyModeTreatment = null)
            as ProductPageMiniShopBrandHeaderSduiData

        assertThat(data.pdpRedesignEnabled).isTrue()
    }

    @Test
    fun `convert returns empty when provider yields no component`() {
        stubProvider(isMobileApp = false, providerReturnsComponent = false)

        val result = recommender.convert(
            context = newContext(),
            data = dataFor(isMobileApp = false, pdpRedesignEnabled = false),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `convert on desktop requests and returns the provider's header`() {
        stubProvider(isMobileApp = false)

        val result = recommender.convert(
            context = newContext(),
            data = dataFor(isMobileApp = false, pdpRedesignEnabled = false),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).containsExactly(originalComponent())
    }

    @Test
    fun `convert on mobile app keeps original style`() {
        stubProvider(isMobileApp = true)

        val result = recommender.convert(
            context = newContext(isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = false),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
    }

    @Test
    fun `convert emits mobile info hierarchy and tablet components when PDP redesign is enabled`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val baseComponent = Component(id = "base")
        val infoHierarchyComponent = Component(headerComponent = HeaderComponent())
        val redesignComponent = Component(id = "redesign")
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = false,
                viewports = listOf(WebClientSize.MOBILE),
            )
        } returns baseComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(
                baseComponent,
                brand,
            )
        } returns infoHierarchyComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildSDUIRedesignComponent(baseComponent, brand)
        } returns redesignComponent

        val result = recommender.convert(
            context = newContext(brand = brand),
            data = dataFor(isMobileApp = false, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).hasSize(2)
        val mobile = result[0]
        assertThat(mobile.headerComponent).isEqualTo(infoHierarchyComponent.headerComponent)
        assertThat(mobile.viewports).containsExactly(WebClientSize.MOBILE)
        assertThat(mobile.style).isEqualTo(
            Component.ComponentStyle(
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
                horizontalSpacing = Spacing.R,
            ),
        )
        assertThat(result[1]).isEqualTo(redesignComponent)
    }

    @Test
    fun `convert on mobile app emits a single info-hierarchy component when PDP redesign is enabled`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val mobileAppComponent = Component(id = "mobile-app")
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = true,
            )
        } returns mobileAppComponent
        val infoHierarchyComponent = Component(headerComponent = HeaderComponent())
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(
                mobileAppComponent,
                brand,
            )
        } returns infoHierarchyComponent

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().headerComponent).isEqualTo(infoHierarchyComponent.headerComponent)
        assertThat(result.single().style).isEqualTo(
            Component.ComponentStyle(
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
                horizontalSpacing = Spacing.R,
            ),
        )
    }

    @Test
    fun `convert on mobile app passes the explanation and its style to the info-hierarchy header and assigns on view`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val mobileAppComponent = Component(id = "mobile-app")
        val infoHierarchyComponent = Component(headerComponent = HeaderComponent(), onView = listOf(VIEW_EVENT))
        stubExplanation()
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = true,
            )
        } returns mobileAppComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(
                mobileAppComponent,
                brand,
                EXPLANATION,
                EXPLANATION_STYLE,
            )
        } returns infoHierarchyComponent

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result.single().headerComponent).isEqualTo(infoHierarchyComponent.headerComponent)
        assertThat(result.single().onView).containsExactly(VIEW_EVENT, ASSIGN_ACTION)
    }

    @Test
    fun `convert on web passes the explanation and its style to both headers and assigns on view`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val baseComponent = Component(id = "base")
        val infoHierarchyComponent = Component(id = "mobile")
        val redesignComponent = Component(id = "redesign")
        stubExplanation()
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = false,
                viewports = listOf(WebClientSize.MOBILE),
            )
        } returns baseComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(
                baseComponent,
                brand,
                EXPLANATION,
                EXPLANATION_STYLE,
            )
        } returns infoHierarchyComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildSDUIRedesignComponent(
                originalComponent = baseComponent,
                brand = brand,
                explanation = EXPLANATION,
                explanationStyle = EXPLANATION_STYLE,
            )
        } returns redesignComponent

        val result = recommender.convert(
            context = newContext(brand = brand),
            data = dataFor(isMobileApp = false, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result.map { it.id }).containsExactly("mobile", "redesign")
        assertThat(result.map { it.onView }).containsOnly(listOf(ASSIGN_ACTION))
    }

    @Test
    fun `finalAdjustment marks the header as having a grid when the layout plan has a grid`() {
        val context = newContext()
        every { layoutPlanProvider.get(context, listOf()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = true,
            showBrandHeader = true,
        )

        val data = recommender.finalAdjustment(
            context = context,
            ownData = dataFor(isMobileApp = false, pdpRedesignEnabled = true).copy(hasGrid = false),
            allRecommenderData = listOf(),
        )

        assertThat(data?.hasGrid).isTrue()
    }

    @Test
    fun `finalAdjustment marks the header as having no grid when the layout plan has no grid`() {
        val context = newContext()
        every { layoutPlanProvider.get(context, listOf()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = false,
            showBrandHeader = true,
        )

        val data = recommender.finalAdjustment(
            context = context,
            ownData = dataFor(isMobileApp = false, pdpRedesignEnabled = true),
            allRecommenderData = listOf(),
        )

        assertThat(data?.hasGrid).isFalse()
    }

    @Test
    fun `finalAdjustment removes the header when the layout plan hides the brand header`() {
        val context = newContext()
        every { layoutPlanProvider.get(context, listOf()) } returns MiniShopLayoutPlan(
            products = mapOf(),
            hasGrid = false,
            showBrandHeader = false,
        )

        val data = recommender.finalAdjustment(
            context = context,
            ownData = dataFor(isMobileApp = false, pdpRedesignEnabled = true),
            allRecommenderData = listOf(),
        )

        assertThat(data).isNull()
    }

    @Test
    fun `convert skips the explanation and its experiment when the grid is removed`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val mobileAppComponent = Component(id = "mobile-app")
        val infoHierarchyComponent = Component(headerComponent = HeaderComponent())
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = true,
            )
        } returns mobileAppComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(
                mobileAppComponent,
                brand,
                null,
            )
        } returns infoHierarchyComponent

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true).copy(hasGrid = false),
            batch = TileBatch.EMPTY,
        )

        assertThat(result.single().onView).isEmpty()
        verify(exactly = 0) { recommendationSubtitleResolver.resolve(any(), any()) }
        verify(exactly = 0) { gridSubtitleStyleResolver.resolve(any()) }
    }

    @Test
    fun `convert on mobile app emits the brand details header when the setting is on and messaging is in the top nav`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        stubMobileAppHeaders(brand)
        stubBrandDetailsHeader(settingEnabled = true, messageEntrypointInTopNav = true)

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).containsExactly(BRAND_DETAILS_HEADER.copy(style = MOBILE_INFO_HIERARCHY_COMPONENT_STYLE))
    }

    @Test
    fun `convert on mobile app keeps the info-hierarchy header when the brand details setting is off`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        stubMobileAppHeaders(brand)
        stubBrandDetailsHeader(settingEnabled = false, messageEntrypointInTopNav = true)

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).containsExactly(INFO_HIERARCHY_HEADER.copy(style = MOBILE_INFO_HIERARCHY_COMPONENT_STYLE))
    }

    @Test
    fun `convert on mobile app keeps the info-hierarchy header when messaging is not in the top nav`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        stubMobileAppHeaders(brand)
        stubBrandDetailsHeader(settingEnabled = true, messageEntrypointInTopNav = false)

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).containsExactly(INFO_HIERARCHY_HEADER.copy(style = MOBILE_INFO_HIERARCHY_COMPONENT_STYLE))
    }

    @Test
    fun `convert on mobile app passes the explanation and its style to the brand details header and assigns on view`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val mobileAppComponent = stubMobileAppHeaders(brand)
        stubBrandDetailsHeader(settingEnabled = true, messageEntrypointInTopNav = true)
        stubExplanation()
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileBrandDetailsHeader(
                mobileAppComponent,
                brand,
                EXPLANATION,
                EXPLANATION_STYLE,
            )
        } returns BRAND_DETAILS_HEADER

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).containsExactly(
            BRAND_DETAILS_HEADER.copy(style = MOBILE_INFO_HIERARCHY_COMPONENT_STYLE, onView = listOf(ASSIGN_ACTION)),
        )
    }

    @Test
    fun `convert on mobile app keeps the info-hierarchy header when the brand details header cannot be built`() {
        val brand = LayoutBrand(token = brandToken.id, name = "Test Brand")
        val mobileAppComponent = stubMobileAppHeaders(brand)
        stubBrandDetailsHeader(settingEnabled = true, messageEntrypointInTopNav = true)
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileBrandDetailsHeader(mobileAppComponent, brand)
        } returns null

        val result = recommender.convert(
            context = newContext(brand = brand, isMobileApp = true),
            data = dataFor(isMobileApp = true, pdpRedesignEnabled = true),
            batch = TileBatch.EMPTY,
        )

        assertThat(result).containsExactly(INFO_HIERARCHY_HEADER.copy(style = MOBILE_INFO_HIERARCHY_COMPONENT_STYLE))
    }

    private fun stubMobileAppHeaders(brand: LayoutBrand): Component {
        val mobileAppComponent = Component(id = "mobile-app")
        every {
            productPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = "req-default",
                isMobileApp = true,
            )
        } returns mobileAppComponent
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(mobileAppComponent, brand)
        } returns INFO_HIERARCHY_HEADER
        every {
            productPageMoreFromBrandHeaderElementProvider.buildMobileBrandDetailsHeader(mobileAppComponent, brand)
        } returns BRAND_DETAILS_HEADER
        return mobileAppComponent
    }

    private fun stubBrandDetailsHeader(settingEnabled: Boolean, messageEntrypointInTopNav: Boolean) {
        every { brandDetailsComponentResolver.shouldUseBrandDetailsComponent(any(), any()) } returns settingEnabled
        every {
            productPageMoreFromBrandHeaderElementProvider.isMessageEntrypointInTopNav()
        } returns messageEntrypointInTopNav
    }

    private fun stubExplanation() {
        every { stringTranslator.get("layout.api.product.more-from-brand.explanation") } returns EXPLANATION
        every { recommendationSubtitleResolver.resolve(any(), any()) } answers {
            secondArg<() -> String?>().invoke()
            RecommendationSubtitle(text = EXPLANATION, onView = listOf(ASSIGN_ACTION))
        }
        every { gridSubtitleStyleResolver.resolve(any()) } returns EXPLANATION_STYLE
    }

    private fun dataFor(
        isMobileApp: Boolean,
        pdpRedesignEnabled: Boolean,
    ): ProductPageMiniShopBrandHeaderSduiData = ProductPageMiniShopBrandHeaderSduiData(
        brandToken = brandToken,
        productToken = productToken,
        requestId = "req-default",
        isMobileApp = isMobileApp,
        pdpRedesignEnabled = pdpRedesignEnabled,
    )
}
