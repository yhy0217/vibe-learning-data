package com.faire.layout.category_page.global_layout_recommenders

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_FULL_WIDTH_TITLE_BANNER_IMAGE_RECOMMENDER
import com.faire.browse.algotorial.util.HexColor
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.session.CurrentUser
import com.faire.images.ImageTags.C1_BANNER_DESKTOP_IMAGE_TAG
import com.faire.images.ImageTags.C1_BANNER_MOBILE_IMAGE_TAG
import com.faire.layout.OnClickEventNames
import com.faire.layout.browse.layout_recommenders.global_layout_recommenders.BrowseFullWidthTitleBannerImageRecommender
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutC1BannerMapping.C1_BACKGROUND_COLOR_MAPPING
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutCategoryBannerHelper
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val DEFAULT_BACKGROUND_COLOUR = "#083114"
private const val DEFAULT_HERO_BANNER_IMAGE_URL =
    "https://cdn.faire.com/fastly/a7468f8f0ee3aad7493bd75b1b09916462094747d1e88490d8bed10cc9b84d51.png"
/**
 * Recommender for the hero banner on the category page for logged-out users.
 */
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
@Singleton
class LoggedOutCategoryPageHeroBannerRecommender @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val loggedOutCategoryBannerHelper: LoggedOutCategoryBannerHelper,
    private val stringTranslator: StringTranslator,
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val browseFullWidthTitleBannerImageRecommender: BrowseFullWidthTitleBannerImageRecommender,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.MARKETING_BANNER,
                placement = LayoutElement.Placement.ABOVE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_HERO_BANNER,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null

        val seasonalHubOverride = maybeGetSeasonalHubElement(context, layoutElement)

        if (seasonalHubOverride != null) {
            return seasonalHubOverride
        }

        if (!loggedOutCategoryBannerHelper.isC1BannerVisible(context, request)) {
            return null
        }

        val pathIdentifier = context.typedRequest<CategoryPageLayoutRequest>()!!.pathIdentifier ?: return null
        val category = context.navigationTree.findCategoryByNavigationPath(pathIdentifier) ?: return null
        val navigationPath = context.navigationTree.findNavigationPath(pathIdentifier)
        val categoryMetadata = categoryMetaTagsFetcher.getCategoryMetadata(
            filterKeys = request.filterKeys + listOf(NAVIGATION_PATH_PREFIX + navigationPath),
            localeKey = context.localeKey,
            navigationTree = context.navigationTree,
        )

        val descriptionText = loggedOutCategoryPageAiContentCache.getAiContent(
            localeKey = localeKeyProvider.get(),
            pathIdentifier = pathIdentifier,
        )?.subtitleAiText ?: stringTranslator.get("layout.category_page.logged_out.hero_banner.main_description")

        val categoryPathIdentifier = category.pathIdentifier!!
        val mappingPathIdentifier = if (categoryPathIdentifier.contains(NEW_PRODUCTS)) {
            categoryPathIdentifier.split("|")
                .filter { it != NEW_PRODUCTS }
                .joinToString("|")
        } else {
            category.pathIdentifier
        }
        val backgroundColor = C1_BACKGROUND_COLOR_MAPPING[mappingPathIdentifier]

        val c1Category = mappingPathIdentifier?.let { context.navigationTree.findCategoryByPathIdentifier(it) }
        val mobileImageUrl = c1Category?.getFirstImageByTags(listOf(C1_BANNER_MOBILE_IMAGE_TAG))?.url
            ?: DEFAULT_HERO_BANNER_IMAGE_URL
        val desktopImageUrl = c1Category?.getFirstImageByTags(listOf(C1_BANNER_DESKTOP_IMAGE_TAG))?.url
            ?: DEFAULT_HERO_BANNER_IMAGE_URL
        val backgroundImages = listOf(
            Image(
                url = mobileImageUrl,
                altText = category.name,
                type = Image.Type.MOBILE,
            ),
            Image(
                url = desktopImageUrl,
                altText = category.name,
                type = Image.Type.DESKTOP,
            ),
        )

        return layoutElement.copy(
            categoryPageIdentifier = pathIdentifier,
            mainText = categoryMetaTagsFetcher.getH1(categoryMetadata),
            descriptionText = descriptionText,
            backgroundColor = backgroundColor ?: DEFAULT_BACKGROUND_COLOUR,
            images = backgroundImages,
            mainTextColor = HexColor.WHITE.hexcode,
        )
    }

    // We have the same design for seasonal hubs, just a different image/text
    private fun maybeGetSeasonalHubElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val pathIdentifier = context.secondaryIdentifier ?: return null
        val category = context.navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return null

        val browseConfig = browseConfigFetcher.getComponentConfig(
            retailerToken = null,
            browseIdentifier = context.secondaryIdentifier,
            componentIdentifier = BROWSE_FULL_WIDTH_TITLE_BANNER_IMAGE_RECOMMENDER,
        ) ?: return null

        val textKey = browseConfig.loggedOutMainTextTranslationString ?: browseConfig.mainTextTranslationString
        val descriptionKey = browseConfig.descriptionTextTranslationString
        val mainTextColor = browseConfig.mainTextColor?.getColorForPlatform(LayoutElement.Platform.WEB)?.hexcode

        return layoutElement.copy(
            categoryPathIdentifier = pathIdentifier,
            mainText = stringTranslator.get(textKey!!),
            descriptionText = stringTranslator.get(descriptionKey!!),
            backgroundColor = DEFAULT_BACKGROUND_COLOUR,
            images = browseFullWidthTitleBannerImageRecommender.getWebImages(category),
            mainTextColor = mainTextColor,
        )
    }
}
