package com.faire.layout.browse.layout_recommenders.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS
import com.faire.category.CategoryPathIdentifiers.VALENTINES_DAY_SHOP
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getImagesByTags
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.DESKTOP_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG
import com.faire.images.ImageTags.MOBILE_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG
import com.faire.images.ImageTags.TABLET_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.SeasonalHubSetting.SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027
import com.faire.layout.browse.layout_recommenders.BrowseGlobalLayoutRecommender
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUICustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.BannerComponent
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveImages
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

private const val APP_IMAGE_WIDTH = 1500L
private const val APP_IMAGE_HEIGHT = 800L
private const val DESKTOP_BANNER_IMAGE_HEIGHT = 320L
private const val TABLET_BANNER_IMAGE_HEIGHT = 320L
private const val TABLET_BANNER_IMAGE_WIDTH = 834L
private const val SEASONAL_HUB_DESKTOP_BANNER_IMAGE_HEIGHT = 240L
private const val SEASONAL_HUB_TABLET_BANNER_IMAGE_HEIGHT = 240L
private const val SEASONAL_HUB_MOBILE_BANNER_IMAGE_HEIGHT = 200L
private const val SEASONAL_HUB_MOBILE_BANNER_IMAGE_WIDTH = 375L

/**
 * This recommender recommends full width title banner images on browse pages
 */
@Singleton
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
class BrowseFullWidthTitleBannerImageRecommender @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val slateDesignTokenConverter: SlateDesignTokenConverter,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : BrowseGlobalLayoutRecommender(), SDUICustomConvertibleRecommender {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(LayoutElement.Platform.WEB, LayoutElement.Platform.APP).map { platform ->
            LayoutElement(
                type = LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                retailerIdentifier = LayoutElementIdentifier.ALL,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                platform = platform,
            )
        }
    }

    override fun updateOrRemoveBrowseLayout(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val category = context.navigationTree.findCategoryByPathIdentifier(context.secondaryIdentifier!!) ?: return null

        val isMobileApp = context.requestInformation.isMobileApp
        val appBackgroundImage = if (isMobileApp) {
            category.getImagesByTags(listOf(MOBILE_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG))
        } else {
            listOf()
        }

        return layoutElement.copy(
            images = getWebImages(category),
            backgroundImage = processAppImageData(appBackgroundImage.firstOrNull()),
            layoutElementDataAssignSettingsOnClientView = settingsToAssignOnHeroView(context),
        )
    }

    private fun settingsToAssignOnHeroView(context: LayoutCompilerContext): List<String> {
        if (context.retailerTokenOptional == null) return listOf()
        val pathIdentifier = context.secondaryIdentifier ?: return listOf()
        if (pathIdentifier !in SEASONAL_HUB_C1_PATH_IDENTIFIERS) return listOf()
        if (pathIdentifier == VALENTINES_DAY_SHOP) return listOf()
        return listOf(SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027.name)
    }

    fun getWebImages(category: Category): List<Image> {
        val webImageTags = listOf(
            MOBILE_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG,
            TABLET_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG,
            DESKTOP_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG,
        )
        return processWebImageData(category.getImagesByTags(webImageTags))
    }

    private fun processWebImageData(images: List<Image>): List<Image> {
        val desktopImage = images.firstOrNull { it.tags.contains(DESKTOP_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG) }?.copy(
            type = Image.Type.DESKTOP,
            height = DESKTOP_BANNER_IMAGE_HEIGHT,
        )
        val tabletImage = images.firstOrNull { it.tags.contains(TABLET_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG) }?.copy(
            type = Image.Type.TABLET,
            height = TABLET_BANNER_IMAGE_HEIGHT,
            width = TABLET_BANNER_IMAGE_WIDTH,
        )
        val mobileImage = images.firstOrNull { it.tags.contains(MOBILE_FULL_WIDTH_TITLE_BANNER_IMAGE_TAG) }?.copy(
            type = Image.Type.MOBILE,
            width = APP_IMAGE_WIDTH,
            height = APP_IMAGE_HEIGHT,
        )

        return listOfNotNull(desktopImage, tabletImage, mobileImage)
    }

    private fun processAppImageData(image: Image?): Image? {
        return image?.copy(
            width = APP_IMAGE_WIDTH,
            height = APP_IMAGE_HEIGHT,
        )
    }

    override fun getConvertedSDUIComponentClasses(layoutElement: LayoutElement): List<KClass<out Message<*, Nothing>>> {
        val isMobile = actionScopedRequestInformation.getIfInScope()?.isMobileApp ?: false

        return if (isMobile) {
            listOf(
                BannerComponent::class,
            )
        } else if (servesSeasonalHubLayout(layoutElement)) {
            listOf(
                BannerComponent::class,
                BannerComponent::class,
            )
        } else {
            listOf(
                BannerComponent::class,
                BannerComponent::class,
                SpacerComponent::class,
                HeaderComponent::class,
            )
        }
    }

    override fun finalizeSDUIComponents(
        conversionInput: LayoutElementConversionInput,
        baseComponents: List<Component>,
    ): List<Component> {
        val layoutElement = if (servesSeasonalHubLayout(conversionInput.layoutElement)) {
            shortenBannerImages(conversionInput.layoutElement)
        } else {
            conversionInput.layoutElement
        }
        val isMobile = actionScopedRequestInformation.getIfInScope()?.isMobileApp ?: false
        val layoutElementImages = layoutElement.images

        val responsiveImages = ResponsiveImages(
            desktopAndAbove = layoutElementImages.filter { it.type == Image.Type.DESKTOP },
            tabletAndAbove = layoutElementImages.filter { it.type == Image.Type.TABLET },
            mobileAndAbove = layoutElementImages.filter { it.type == Image.Type.MOBILE },
        )

        return if (isMobile) {
            listOf(
                getBannerComponent(layoutElement, responsiveImages, baseComponents.first(), LayoutElement.Platform.APP),
            ) + baseComponents.drop(1)
        } else {
            listOf(
                getBannerComponent(layoutElement, responsiveImages, baseComponents[0], LayoutElement.Platform.WEB_MOBILE),
                getBannerComponent(layoutElement, responsiveImages, baseComponents[1], LayoutElement.Platform.WEB_DESKTOP),
            ) + baseComponents.drop(2)
        }
    }

    private fun servesSeasonalHubLayout(layoutElement: LayoutElement): Boolean {
        return layoutElement.categoryPageIdentifier in SEASONAL_HUB_C1_PATH_IDENTIFIERS
    }

    private fun shortenBannerImages(layoutElement: LayoutElement): LayoutElement {
        return layoutElement.copy(
            images = layoutElement.images.map { image ->
                when {
                    image.type == Image.Type.DESKTOP -> image.copy(height = SEASONAL_HUB_DESKTOP_BANNER_IMAGE_HEIGHT)
                    image.type == Image.Type.TABLET -> image.copy(height = SEASONAL_HUB_TABLET_BANNER_IMAGE_HEIGHT)
                    image.type == Image.Type.MOBILE -> image.shortenToMobileBanner()
                    else -> image
                }
            },
            backgroundImage = layoutElement.backgroundImage?.shortenToMobileBanner(),
        )
    }

    private fun Image.shortenToMobileBanner(): Image {
        return copy(
            width = SEASONAL_HUB_MOBILE_BANNER_IMAGE_WIDTH,
            height = SEASONAL_HUB_MOBILE_BANNER_IMAGE_HEIGHT,
        )
    }

    private fun getBannerComponent(
        layoutElement: LayoutElement,
        responsiveImages: ResponsiveImages,
        originalComponent: Component,
        platform: LayoutElement.Platform,
    ): Component {
        val originalBanner = originalComponent.bannerComponent!!
        val isWebDesktop = platform == LayoutElement.Platform.WEB_DESKTOP
        val descriptionText = layoutElement.descriptionText?.takeIf { isWebDesktop && it.isNotBlank() }
        val descriptionColor = slateDesignTokenConverter.convertTextColor(layoutElement.descriptionTextColor)
        return originalComponent.copy(
            bannerComponent = originalBanner.copy(
                // TODO: Remove the legacy description and title at SDUIText dual-write cleanup.
                description = listOfNotNull(
                    descriptionText?.let { text ->
                        TextElement(
                            text = text,
                            style = TextElement.TextElementStyle(
                                type = TextStyleType.PARAGRAPH,
                                color = descriptionColor,
                            ),
                        )
                    },
                ),
                bannerDescription = listOfNotNull(
                    descriptionText?.let { text ->
                        sduiTextSiblingDualWriter.ifEnabled {
                            SDUITextFactory.createSDUIText(
                                content = text,
                                type = TextStyleType.PARAGRAPH,
                                color = descriptionColor,
                            )
                        }
                    },
                ),
                images = buildList {
                    if (platform == LayoutElement.Platform.APP && layoutElement.backgroundImage != null) {
                        add(layoutElement.backgroundImage!!)
                    }
                },
                responsiveImages = responsiveImages,
                title = originalBanner.title.takeIf { isWebDesktop },
                bannerTitle = originalBanner.bannerTitle.takeIf { isWebDesktop },
            ),
            viewports = if (platform == LayoutElement.Platform.WEB_DESKTOP) {
                listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
            } else {
                listOf(WebClientSize.MOBILE)
            },
        )
    }
}
