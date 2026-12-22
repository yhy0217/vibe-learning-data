package com.faire.layout.browse.layout_recommenders.global_layout_recommenders

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_MOBILE_SIMPLE_TEXT_BANNER_RECOMMENDER
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.category.CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.browse.utils.BrowseComponentTextResolver
import com.faire.layout.browse.utils.BrowseComponentTextResolver.DEFAULT_MAIN_TEXT_COLOR
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.browse.utils.BrowseSaleBannerEligibility
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Renders the browse/category page product grid header (simple text banner) for mobile apps as an
 * SDUI [Component].
 *
 * Registered as its own algotorial component (via `BROWSE_MOBILE_SIMPLE_TEXT_BANNER_SDUI_RECOMMENDER`),
 * so [BrowseConfigFetcher] resolves its recommendation config using [getRecommenderClassName]
 * (not [RecommenderConfig.recommenderClassNameOverride]). Only the emitted `onClickEventName` is
 * intentionally kept on the legacy `BROWSE_MOBILE_SIMPLE_TEXT_BANNER_RECOMMENDER` identifier so
 * page-load analytics stay continuous across the retired migration.
 */
@Singleton
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class BrowseMobileSimpleTextBannerSduiProducerRecommender @Inject internal constructor(
    private val browseExperienceChecker: BrowseExperienceChecker,
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val stringTranslator: StringTranslator,
    private val slateDesignTokenConverter: SlateDesignTokenConverter,
) : ComponentProducerRecommender<BrowseMobileSimpleTextBannerUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (!context.requestInformation.isMobileApp) return@produced null

            val pathIdentifier = context.secondaryIdentifier ?: return@produced null
            if (pathIdentifier in SEASONAL_HUB_C1_PATH_IDENTIFIERS) return@produced null
            if (!browseExperienceChecker.isEligible(context.navigationTree, pathIdentifier)) return@produced null

            val componentConfiguration = browseConfigFetcher.getComponentConfig(
                retailerToken = context.retailerTokenOptional,
                browseIdentifier = pathIdentifier,
                componentIdentifier = getRecommenderClassName(),
            ) ?: return@produced null

            val platform = LayoutElement.Platform.APP
            BrowseMobileSimpleTextBannerUpdatedData(
                onClickEventName = BrowseComponentTextResolver.resolveOnClickEventName(
                    componentConfiguration = componentConfiguration,
                    defaultOnClickEventName = BrowseComponentTextResolver.defaultOnClickEventName(
                        componentIdentifier = BROWSE_MOBILE_SIMPLE_TEXT_BANNER_RECOMMENDER,
                        pathIdentifier = pathIdentifier,
                        platform = platform,
                    ),
                ),
                mainText = componentConfiguration.mainTextTranslationString?.let(stringTranslator::get),
                mainTextColor = componentConfiguration.mainTextColor
                    ?.getColorForPlatform(platform)?.hexcode
                    ?: DEFAULT_MAIN_TEXT_COLOR,
                descriptionText = componentConfiguration.descriptionTextTranslationString?.let(stringTranslator::get),
                descriptionTextColor = componentConfiguration.descriptionTextColor?.hexcode,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrowseMobileSimpleTextBannerUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!

        val component = SDUIHeaderComponentFactory.buildSimpleTextHeaderComponent(
            logging = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
            title = data.mainText,
            subtitle = data.descriptionText,
            titleColor = slateDesignTokenConverter.convertTextColor(data.mainTextColor),
            subtitleColor = slateDesignTokenConverter.convertTextColor(data.descriptionTextColor),
        ) ?: return listOf()

        return listOf(component)
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: BrowseMobileSimpleTextBannerUpdatedData,
        allRecommenderData: List<RecommenderData>,
    ): BrowseMobileSimpleTextBannerUpdatedData? {
        return if (BrowseSaleBannerEligibility.isEligible(context.secondaryIdentifier, allRecommenderData)) {
            ownData
        } else {
            null
        }
    }
}

data class BrowseMobileSimpleTextBannerUpdatedData(
    override val onClickEventName: String?,
    val mainText: String?,
    val mainTextColor: String?,
    val descriptionText: String?,
    val descriptionTextColor: String?,
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.SIMPLE_TEXT_BANNER
}
