package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.category.CategoryNames
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.LayoutServiceSetting.MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerRecommendationService.Payload
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUIBannerComponentConversionHelper
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMarketBannerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CTA_STRING_KEY = MarketHeroBannerHomepageRecommender.CTA_STRING_KEY

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class MarketHeroBannerHomepageSduiProducerRecommender @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val slateDesignTokenConverter: SlateDesignTokenConverter,
    private val sduiBannerComponentConversionHelper: SDUIBannerComponentConversionHelper,
    private val settings: Settings,
) : ComponentProducerRecommender<MarketHeroBannerUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext, marketHeroPayload: Payload?): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            if (!settings.get(retailerSessionData, MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624)) {
                return@produced null
            }

            val payload = marketHeroPayload ?: return@produced null

            MarketHeroBannerUpdatedData(
                onClickEventName = payload.skeleton.onClickEventName,
                primaryMarketLogoImage = payload.skeleton.primaryMarketLogoImage,
                backgroundMarketIconImage = payload.skeleton.backgroundMarketIconImage,
                descriptionText = payload.descriptionText,
                descriptionTextColor = payload.skeleton.descriptionTextColor,
                backgroundColor = payload.skeleton.backgroundColor,
                promotionalEventName = payload.promotionalEventName,
                isApp = context.platform == LayoutElement.Platform.APP,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: MarketHeroBannerUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val button = if (data.isApp) {
            null
        } else {
            val ctaLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).categoryPageWithFilterQueryParams(
                isSuppliersPage = true,
                categoryUrlId = CategoryNames.ALL_BRANDS,
                filterQueryParams = "filters=maker_special%3Atoggle",
            ).toString()
            sduiBannerComponentConversionHelper.ctaToButtonElement(
                ctaText = stringTranslator.get(CTA_STRING_KEY, data.promotionalEventName),
                ctaLink = ctaLink,
                isMarketBanner = true,
            )
        }

        val backgroundColor = slateDesignTokenConverter.convertBackgroundServerColor(data.backgroundColor)
        return listOf(
            SDUIMarketBannerComponentFactory.buildHomepageHeroShowtimeComponent(
                description = layoutElementTranslator.translateSingleString(data.descriptionText)?.let {
                    SDUITextFactory.createSDUIText(
                        content = it,
                        type = TextStyleType.SUBHEADING,
                        color = slateDesignTokenConverter.convertTextColor(data.descriptionTextColor),
                        decorators = listOf(TextDecorator.EMPHASIS),
                    )
                },
                images = SDUIMarketBannerComponentFactory.HomepageHeroShowtimeImagesSpec(
                    primaryMarketLogo = data.primaryMarketLogoImage,
                    backgroundMarketIcon = data.backgroundMarketIconImage,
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
                    componentName = data.onClickEventName!!,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                ),
                componentContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(data.onClickEventName),
            ),
        )
    }
}

data class MarketHeroBannerUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String? = null,
    val primaryMarketLogoImage: Image?,
    val backgroundMarketIconImage: Image?,
    val descriptionText: String?,
    val descriptionTextColor: String?,
    val backgroundColor: String?,
    val promotionalEventName: String,
    val isApp: Boolean,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = null
}
