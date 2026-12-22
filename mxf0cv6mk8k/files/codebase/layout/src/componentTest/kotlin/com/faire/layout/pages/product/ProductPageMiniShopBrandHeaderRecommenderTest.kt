package com.faire.layout.pages.product

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714
import com.faire.layout.product_page.ProductPageMiniShopBrandHeaderRecommender
import com.faire.layout.product_page.ProductPageMoreFromBrandHeaderElementProvider
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIIconButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_P
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopBrandHeaderRecommenderTest {

    private val mockLayoutCompilerContextProvider = mockk<ActionScoped<LayoutCompilerContext>>()
    private val mockProductPageMoreFromBrandHeaderElementProvider = mockk<ProductPageMoreFromBrandHeaderElementProvider>()
    private val mockActionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()

    private val recommender = recommender(isDualWriteEnabled = false)

    private val brandToken = "brand_123".toToken<BRAND>()
    private val productToken = "product_456".toToken<PRODUCT>()
    private val requestId = "request_789"
    private val retailerSessionData = mockk<RetailerSessionData>()

    private fun originalComponent(): Component = Component(
        headerComponent = HeaderComponent(
            title = TextElement(
                text = "Shop more from Brand",
                style = TextElement.TextElementStyle(
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                ),
            ),
            subTitle = TextElement(
                text = "• Brooklyn, NY",
                style = TextElement.TextElementStyle(
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                ),
            ),
        ),
    )

    private fun setupTestContext(
        isMobileApp: Boolean,
        pdpRedesignEnabled: Boolean = false,
        providerReturnsComponent: Boolean = true,
    ): LayoutBrand {
        val mockContext = mockk<LayoutCompilerContext>()
        val brand = mockk<LayoutBrand> {
            every { token } returns brandToken.id
            every { name } returns "Test Brand"
        }

        every { mockLayoutCompilerContextProvider.get() } returns mockContext
        every { mockContext.brand } returns brand
        every { mockContext.identifier } returns productToken.id
        every { mockContext.requestId } returns requestId
        every { mockContext.sessionData } returns retailerSessionData

        val mockRequestInformation = mockk<RequestInformation>()
        every { mockRequestInformation.isMobileApp } returns isMobileApp
        every { mockActionScopedRequestInformation.getIfInScope() } returns mockRequestInformation

        every { settings.get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_BTF_260810) } returns pdpRedesignEnabled

        every {
            mockProductPageMoreFromBrandHeaderElementProvider.getBrandMiniShopHeader(
                brandToken = brandToken,
                productToken = productToken,
                requestId = requestId,
            )
        } returns if (providerReturnsComponent) originalComponent() else null

        return brand
    }

    @Test
    fun `getConvertedSDUIComponentClasses returns HeaderComponent`() {
        val result = recommender.getConvertedSDUIComponentClasses(mockk())
        assertThat(result).containsExactly(HeaderComponent::class)
    }

    @Test
    fun `updateOrRemoveElement yields to the modern recommender when the migration setting is on`() {
        val mockContext = mockk<LayoutCompilerContext>()
        every { mockContext.request } returns ProductPageLayoutRequest(isSDUI = true)
        every { mockContext.sessionData } returns retailerSessionData
        every {
            settings.get(retailerSessionData, LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714)
        } returns true

        val result = recommender.updateOrRemoveElement(mockContext, LayoutElement())

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns the element when the migration setting is off`() {
        val mockContext = mockk<LayoutCompilerContext>()
        every { mockContext.request } returns ProductPageLayoutRequest(isSDUI = true)
        every { mockContext.sessionData } returns retailerSessionData
        every {
            settings.get(retailerSessionData, LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714)
        } returns false
        val layoutElement = LayoutElement()

        val result = recommender.updateOrRemoveElement(mockContext, layoutElement)

        assertThat(result).isSameAs(layoutElement)
    }

    @Test
    fun `finalizeSDUIComponents on desktop sets title style to SUBHEADING`() {
        setupTestContext(isMobileApp = false)

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
        assertThat(result.single().viewports).isEmpty()
    }

    @Test
    fun `finalizeSDUIComponents on desktop derives SDUIText siblings from the restyled header when dual write is enabled`() {
        setupTestContext(isMobileApp = false)

        val result = recommender(isDualWriteEnabled = true).finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        with(result.single().headerComponent!!) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleElement)
                .isEqualTo(SDUITextFactory.convertTextElementToSDUIText(title!!, TEXT_ACCESSIBILITY_ATTRIBUTE_H1))
            assertThat(subTitleElement)
                .isEqualTo(SDUITextFactory.convertTextElementToSDUIText(subTitle!!, TEXT_ACCESSIBILITY_ATTRIBUTE_P))
            assertThat(subTitleElement!!.slateTextSegments.single().content).isEqualTo("• Brooklyn, NY")
        }
    }

    @Test
    fun `finalizeSDUIComponents sends no SDUIText siblings when dual write is disabled`() {
        setupTestContext(isMobileApp = false)

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        with(result.single().headerComponent!!) {
            assertThat(titleElement).isNull()
            assertThat(subTitleElement).isNull()
        }
    }

    @Test
    fun `finalizeSDUIComponents on mobile app keeps original style`() {
        setupTestContext(isMobileApp = true)

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
    }

    @Test
    fun `finalizeSDUIComponents on desktop applies responsive spacing`() {
        setupTestContext(isMobileApp = false)

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        assertThat(result.single().style!!.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(
                desktopAndAbove = Spacing.SPACING_NONE,
                mobileAndAbove = Spacing.R,
            ),
        )
        assertThat(result.single().style!!.horizontalSpacing).isNull()
    }

    @Test
    fun `finalizeSDUIComponents on mobile app uses regular horizontal spacing`() {
        setupTestContext(isMobileApp = true)

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        assertThat(result.single().style!!.horizontalSpacing).isEqualTo(Spacing.R)
        assertThat(result.single().style!!.responsiveHorizontalSpacing).isNull()
    }

    @Test
    fun `finalizeSDUIComponents returns empty when no component from provider`() {
        setupTestContext(isMobileApp = false, providerReturnsComponent = false)

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `finalizeSDUIComponents emits mobile info hierarchy and tablet components when PDP redesign is enabled`() {
        val brand = setupTestContext(isMobileApp = false, pdpRedesignEnabled = true)
        val mobileHeader = Component(
            headerComponent = HeaderComponent(trailingIconButtonElement = SDUIIconButton()),
        )
        val redesignComponent = Component(headerComponent = HeaderComponent())
        every {
            mockProductPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(
                any(),
                brand,
            )
        } returns mobileHeader
        every {
            mockProductPageMoreFromBrandHeaderElementProvider.buildRedesignComponent(any(), brand)
        } returns redesignComponent

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        assertThat(result).hasSize(2)

        val mobileComponent = result.single { it.viewports == listOf(WebClientSize.MOBILE) }
        assertThat(mobileComponent.headerComponent!!.trailingIconButtonElement).isNotNull()
        assertThat(mobileComponent.style).isEqualTo(
            Component.ComponentStyle(
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
                horizontalSpacing = Spacing.R,
            ),
        )

        val tabletComponent = result.single {
            it.viewports == listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }
        // 16px (--slate-dimensions-4) gap between the header row and the grid below it.
        assertThat(tabletComponent.style!!.bottomSpacing).isEqualTo(Spacing.R)
        assertThat(tabletComponent.headerComponent).isEqualTo(redesignComponent.headerComponent)
    }

    @Test
    fun `finalizeSDUIComponents on mobile app emits only the info hierarchy header when the setting is on`() {
        val brand = setupTestContext(isMobileApp = true, pdpRedesignEnabled = true)
        val mobileHeader = Component(
            headerComponent = HeaderComponent(trailingIconButtonElement = SDUIIconButton()),
        )
        every {
            mockProductPageMoreFromBrandHeaderElementProvider.buildMobileInfoHierarchyHeader(any(), brand)
        } returns mobileHeader

        val result = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(layoutElement = LayoutElement()),
            baseComponents = listOf(Component()),
        )

        // No viewport scoping and no tablet variant: the app renders a single header.
        assertThat(result.single().viewports).isEmpty()
        assertThat(result.single().headerComponent!!.trailingIconButtonElement).isNotNull()
        assertThat(result.single().style).isEqualTo(
            Component.ComponentStyle(
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
                horizontalSpacing = Spacing.R,
            ),
        )
    }

    private fun recommender(isDualWriteEnabled: Boolean): ProductPageMiniShopBrandHeaderRecommender {
        return ProductPageMiniShopBrandHeaderRecommender(
            layoutCompilerContextProvider = mockLayoutCompilerContextProvider,
            productPageMoreFromBrandHeaderElementProvider = mockProductPageMoreFromBrandHeaderElementProvider,
            actionScopedRequestInformation = mockActionScopedRequestInformation,
            settings = settings,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
        )
    }
}
