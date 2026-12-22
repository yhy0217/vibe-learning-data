package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.category.CategoryNames
import com.faire.common.UrlFactory
import com.faire.common.runIf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.LayoutServiceSetting.MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUISingleComponentCustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUIBannerComponentConversionHelper
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMarketBannerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.IdentifierBasedLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.MarketBannerComponent
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class MarketHeroBannerHomepageRecommender @Inject internal constructor(
    private val marketHeroBannerRecommendationService: MarketHeroBannerRecommendationService,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val slateDesignTokenConverter: SlateDesignTokenConverter,
    private val sduiBannerComponentConversionHelper: SDUIBannerComponentConversionHelper,
    private val settings: Settings,
) : IdentifierBasedLayoutRecommender(), SDUISingleComponentCustomConvertibleRecommender {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        val skeleton = marketHeroBannerRecommendationService.resolveOfflineSkeleton(context.retailerToken)
            ?: return listOf()
        return listOf(marketHeroBannerRecommendationService.toOfflineLayoutElement(skeleton))
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        if (settings.get(retailerSessionData, MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624)) {
            return null
        }

        val isApp = context.platform == LayoutElement.Platform.APP
        val payload = marketHeroBannerRecommendationService.resolveOnlinePayload(
            retailerToken = context.retailerToken,
            layoutElementRetailerToken = layoutElement.retailerIdentifier?.toToken(),
        )
            ?: return null

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return layoutElement.copy(
            descriptionText = payload.descriptionText,
        ).runIf(!isApp) {
            copy(
                ctaLink = urlFactory.categoryPageWithFilterQueryParams(
                    isSuppliersPage = true,
                    categoryUrlId = CategoryNames.ALL_BRANDS,
                    filterQueryParams = "filters=maker_special%3Atoggle",
                ).toString(),
                ctaText = layoutElementTranslator.get(
                    CTA_STRING_KEY,
                    payload.promotionalEventName,
                ),
            )
        }
    }

    override fun getConvertedSDUIComponentClass(
        layoutElement: LayoutElement,
    ): KClass<out Message<*, Nothing>>? = MarketBannerComponent::class

    override fun finalizeSDUIComponent(
        conversionInput: LayoutElementConversionInput,
        baseComponent: Component,
    ): Component? {
        val layoutElement = conversionInput.layoutElement
        val button = sduiBannerComponentConversionHelper.bannerCtaToButtonElement(
            layoutElement = layoutElement,
            isMarketBanner = true,
        )
        val backgroundColor = slateDesignTokenConverter.convertBackgroundServerColor(layoutElement.backgroundColor)
        return SDUIMarketBannerComponentFactory.buildHomepageHeroShowtimeComponent(
            description = layoutElement.descriptionText?.let {
                SDUITextFactory.createSDUIText(
                    content = it,
                    type = TextStyleType.SUBHEADING,
                    color = slateDesignTokenConverter.convertTextColor(layoutElement.descriptionTextColor),
                    decorators = listOf(TextDecorator.EMPHASIS),
                )
            },
            images = SDUIMarketBannerComponentFactory.HomepageHeroShowtimeImagesSpec(
                primaryMarketLogo = layoutElement.images.firstOrNull(),
                backgroundMarketIcon = layoutElement.images.lastOrNull(),
            ),
            includeSDUITextSiblings = settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106),
            backgroundColor = backgroundColor,
            button = button,
            componentContainerStyle = SDUIMarketBannerComponentFactory.containerStyleWithSpacing(
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
                backgroundColor = backgroundColor,
            ),
            logging = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = baseComponent.loggingData?.componentName
                    ?: layoutElement.onClickEventName
                    ?: "",
                componentInstanceIdentifier = baseComponent.loggingData?.componentInstanceIdentifier,
                requiredForPageLoadAnalytics = baseComponent.isRequiredForInteractivity ?: false,
                requestId = baseComponent.loggingData?.requestId,
            ),
            componentContainerDefinition = baseComponent.loggingData?.componentContainerDefinition
                ?: ComponentContainerDefinitionConverter.getComponentContainerDefinition(layoutElement.onClickEventName),
            viewports = baseComponent.viewports,
            onView = baseComponent.onView,
        )
    }

    companion object {
        const val CTA_STRING_KEY = "fixed_title.insider_market.market_hub.cta"
    }
}
