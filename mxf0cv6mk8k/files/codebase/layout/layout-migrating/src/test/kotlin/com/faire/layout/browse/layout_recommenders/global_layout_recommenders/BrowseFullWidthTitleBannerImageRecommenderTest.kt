package com.faire.layout.browse.layout_recommenders.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.BROWSE_TEST_HUB
import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryPathIdentifiers.VALENTINES_DAY_SHOP
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.SeasonalHubSetting.SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.proto.data.BannerComponent
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveImages
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.TextElement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val NON_SEASONAL_PAGE = "women"
private val DESKTOP_IMAGE = Image(type = Image.Type.DESKTOP, height = 320L)
private val TABLET_IMAGE = Image(type = Image.Type.TABLET, width = 834L, height = 320L)
private val MOBILE_IMAGE = Image(type = Image.Type.MOBILE, width = 1500L, height = 800L)
private val BANNER_IMAGES = listOf(DESKTOP_IMAGE, TABLET_IMAGE, MOBILE_IMAGE)
private val APP_BACKGROUND_IMAGE = Image(url = "background.jpg", width = 1500L, height = 800L)
private const val TITLE = "The Fall Shop"
private const val DESCRIPTION = "Shop the season"
private const val CONVERTER_DESCRIPTION = "Converter description"
private val TITLE_SDUI_TEXT = SDUITextFactory.convertTextElementToSDUIText(TextElement(text = TITLE))

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class BrowseFullWidthTitleBannerImageRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    private val recommender = recommender(isDualWriteEnabled = false)

    @Test
    fun `serves the banner alone to apps`() {
        givenMobileApp()

        val componentClasses = recommender.getConvertedSDUIComponentClasses(layoutElement(FALL_SHOP))

        assertThat(componentClasses).containsExactly(BannerComponent::class)
    }

    @Test
    fun `drops the banner title and description siblings on the app banner when dual write is enabled`() {
        givenMobileApp()

        val components = recommender(isDualWriteEnabled = true).finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(
                layoutElement = layoutElement(NON_SEASONAL_PAGE).copy(descriptionText = DESCRIPTION),
            ),
            baseComponents = listOf(bannerBaseComponentWithSiblings()),
        )

        with(components.single().bannerComponent!!) {
            assertThat(title).isNull()
            assertThat(bannerTitle).isNull()
            assertThat(description).isEmpty()
            assertThat(bannerDescription).isEmpty()
        }
    }

    @Test
    fun `keeps the title sibling and builds the description sibling on the desktop banner when dual write is enabled`() {
        givenWeb()

        val components = recommender(isDualWriteEnabled = true).finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(
                layoutElement = layoutElement(NON_SEASONAL_PAGE).copy(descriptionText = DESCRIPTION),
            ),
            baseComponents = listOf(bannerBaseComponentWithSiblings(), bannerBaseComponentWithSiblings()),
        )

        with(components[0].bannerComponent!!) {
            assertThat(bannerTitle).isNull()
            assertThat(bannerDescription).isEmpty()
        }
        with(components[1].bannerComponent!!) {
            assertThat(bannerTitle).isEqualTo(TITLE_SDUI_TEXT)
            assertThat(description.single().text).isEqualTo(DESCRIPTION)
            assertThat(bannerDescription)
                .containsExactly(SDUITextFactory.convertTextElementToSDUIText(description.single()))
        }
    }

    @Test
    fun `does not build the description sibling when dual write is disabled`() {
        givenWeb()

        val components = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(
                layoutElement = layoutElement(NON_SEASONAL_PAGE).copy(descriptionText = DESCRIPTION),
            ),
            baseComponents = listOf(bannerBaseComponent(title = TITLE), bannerBaseComponent(title = TITLE)),
        )

        with(components[1].bannerComponent!!) {
            assertThat(description.single().text).isEqualTo(DESCRIPTION)
            assertThat(bannerTitle).isNull()
            assertThat(bannerDescription).isEmpty()
        }
    }

    @Test
    fun `serves a shorter background image to apps on a seasonal hub`() {
        givenMobileApp()

        val components = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(
                layoutElement = layoutElement(FALL_SHOP).copy(
                    images = BANNER_IMAGES,
                    backgroundImage = APP_BACKGROUND_IMAGE,
                ),
            ),
            baseComponents = listOf(bannerBaseComponent()),
        )

        val banner = components.single().bannerComponent!!
        assertThat(banner.images).containsExactly(APP_BACKGROUND_IMAGE.copy(width = 375L, height = 200L))
        assertThat(banner.responsiveImages!!.mobileAndAbove)
            .containsExactly(MOBILE_IMAGE.copy(width = 375L, height = 200L))
    }

    @Test
    fun `serves the banner without the title below it to web on a seasonal hub`() {
        givenWeb()

        val componentClasses = recommender.getConvertedSDUIComponentClasses(layoutElement(FALL_SHOP))

        assertThat(componentClasses).containsExactly(BannerComponent::class, BannerComponent::class)
    }

    @Test
    fun `serves shorter banner images and keeps the desktop banner text on a seasonal hub`() {
        givenWeb()

        val components = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(
                layoutElement = layoutElement(FALL_SHOP).copy(images = BANNER_IMAGES),
            ),
            baseComponents = listOf(bannerBaseComponent(), bannerBaseComponent(title = "The Fall Shop")),
        )

        assertThat(components[1].bannerComponent!!.title!!.text).isEqualTo("The Fall Shop")
        assertThat(components.first().bannerComponent!!.responsiveImages).isEqualTo(
            ResponsiveImages(
                desktopAndAbove = listOf(DESKTOP_IMAGE.copy(height = 240L)),
                tabletAndAbove = listOf(TABLET_IMAGE.copy(height = 240L)),
                mobileAndAbove = listOf(MOBILE_IMAGE.copy(width = 375L, height = 200L)),
            ),
        )
    }

    @Test
    fun `keeps the banner image sizes off a seasonal hub`() {
        givenWeb()

        val components = recommender.finalizeSDUIComponents(
            conversionInput = LayoutElementConversionInput(
                layoutElement = layoutElement(NON_SEASONAL_PAGE).copy(images = BANNER_IMAGES),
            ),
            baseComponents = listOf(bannerBaseComponent(), bannerBaseComponent()),
        )

        assertThat(components.first().bannerComponent!!.responsiveImages).isEqualTo(
            ResponsiveImages(
                desktopAndAbove = listOf(DESKTOP_IMAGE),
                tabletAndAbove = listOf(TABLET_IMAGE),
                mobileAndAbove = listOf(MOBILE_IMAGE),
            ),
        )
    }

    @Test
    fun `leaves the web component list unchanged off a seasonal hub`() {
        givenWeb()

        val componentClasses = recommender.getConvertedSDUIComponentClasses(layoutElement(NON_SEASONAL_PAGE))

        assertThat(componentClasses).containsExactly(
            BannerComponent::class,
            BannerComponent::class,
            SpacerComponent::class,
            HeaderComponent::class,
        )
    }

    @Test
    fun `assigns the product search setting on hero view for a retailer on a seasonal hub`() {
        val layoutElement = recommender.updateOrRemoveBrowseLayout(
            compilerContext(pathIdentifier = FALL_SHOP, retailerToken = Token.generate()),
            layoutElement(FALL_SHOP),
        )

        assertThat(layoutElement!!.layoutElementDataAssignSettingsOnClientView)
            .containsExactly(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027.name)
    }

    @Test
    fun `does not assign the product search setting on hero view without a retailer`() {
        val layoutElement = recommender.updateOrRemoveBrowseLayout(
            compilerContext(pathIdentifier = FALL_SHOP, retailerToken = null),
            layoutElement(FALL_SHOP),
        )

        assertThat(layoutElement!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    @Test
    fun `does not assign the product search setting on hero view off a seasonal hub C1`() {
        val browseTestHub = recommender.updateOrRemoveBrowseLayout(
            compilerContext(pathIdentifier = BROWSE_TEST_HUB, retailerToken = Token.generate()),
            layoutElement(BROWSE_TEST_HUB),
        )
        val nonHub = recommender.updateOrRemoveBrowseLayout(
            compilerContext(pathIdentifier = NON_SEASONAL_PAGE, retailerToken = Token.generate()),
            layoutElement(NON_SEASONAL_PAGE),
        )

        assertThat(browseTestHub!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
        assertThat(nonHub!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    @Test
    fun `does not assign the product search setting on hero view for Valentines Day Shop`() {
        val layoutElement = recommender.updateOrRemoveBrowseLayout(
            compilerContext(pathIdentifier = VALENTINES_DAY_SHOP, retailerToken = Token.generate()),
            layoutElement(VALENTINES_DAY_SHOP),
        )

        assertThat(layoutElement!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    private fun givenMobileApp() {
        every { actionScopedRequestInformation.getIfInScope() } returns
            mockk<RequestInformation> { every { isMobileApp } returns true }
    }

    private fun givenWeb() {
        every { actionScopedRequestInformation.getIfInScope() } returns
            mockk<RequestInformation> { every { isMobileApp } returns false }
    }

    private fun recommender(isDualWriteEnabled: Boolean): BrowseFullWidthTitleBannerImageRecommender {
        return BrowseFullWidthTitleBannerImageRecommender(
            actionScopedRequestInformation = actionScopedRequestInformation,
            slateDesignTokenConverter = mockk<SlateDesignTokenConverter>(relaxed = true),
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
        )
    }

    private fun bannerBaseComponentWithSiblings(): Component {
        return Component(
            bannerComponent = BannerComponent(
                title = TextElement(text = TITLE),
                description = listOf(TextElement(text = CONVERTER_DESCRIPTION)),
                bannerTitle = TITLE_SDUI_TEXT,
                bannerDescription = listOf(SDUITextFactory.createSDUIText(content = CONVERTER_DESCRIPTION)),
            ),
        )
    }

    private fun bannerBaseComponent(title: String? = null): Component {
        return Component(bannerComponent = BannerComponent(title = title?.let { TextElement(text = it) }))
    }

    private fun layoutElement(pathIdentifier: String): LayoutElement {
        return LayoutElement(
            type = LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER,
            categoryPageIdentifier = pathIdentifier,
        )
    }

    private fun compilerContext(
        pathIdentifier: String,
        retailerToken: Token<RETAILER>?,
    ): UnimplementedLayoutCompilerContext {
        val navigationTree = mockk<CategoryTree> {
            every { findCategoryByPathIdentifier(pathIdentifier, false) } returns Category()
        }
        val requestInformation = mockk<RequestInformation> {
            every { isMobileApp } returns false
        }
        return object : UnimplementedLayoutCompilerContext() {
            override val retailerTokenOptional = retailerToken
            override val navigationTree = navigationTree
            override val requestInformation = requestInformation
        }.apply { setSecondaryIdentifier(pathIdentifier) }
    }
}
