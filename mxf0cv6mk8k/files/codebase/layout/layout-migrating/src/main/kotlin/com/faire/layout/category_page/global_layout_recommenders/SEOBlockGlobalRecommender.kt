package com.faire.layout.category_page.global_layout_recommenders

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_SEO_BLOCK_GLOBAL_RECOMMENDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.session.CurrentUser
import com.faire.images.ImageTags.C1_SEO_IMAGE_TAG
import com.faire.layout.OnClickEventNames
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.category_page.global_layout_recommenders.logged_out.LoggedOutC1BannerMapping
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

private const val C1_LEVEL = 1

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
@Singleton
class SEOBlockGlobalRecommender @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val stringTranslator: StringTranslator,
    private val browseConfigFetcher: BrowseConfigFetcher,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.IN_PAGE_IMAGE,
                platform = LayoutElement.Platform.WEB,
                placement = LayoutElement.Placement.ABOVE_FOOTER,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_SEO_BLOCK,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>()
        if (request?.productType != null) {
            return null
        }
        val pathIdentifier = context.secondaryIdentifier ?: return null
        val category = context.navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return null

        // Check for seasonal hub SEO block first
        val seasonalHubSeoElement = maybeGetSeasonalHubSeoElement(context, layoutElement)
        if (seasonalHubSeoElement != null) {
            return seasonalHubSeoElement
        }

        val isC1 = category.treeLevel == C1_LEVEL
        val navigationPath = context.navigationTree.findNavigationPath(pathIdentifier)
        val c1PathIdentifier = navigationPath
            .split("|")
            .firstOrNull()
            ?.let { context.navigationTree.findCategoryByNavigationPath(it)?.pathIdentifier }

        val metaTags = categoryMetaTagsFetcher.get(
            filterKeys = listOf("$NAVIGATION_PATH_PREFIX$navigationPath"),
        )

        val aiContent = loggedOutCategoryPageAiContentCache.getAiContent(
            localeKey = localeKeyProvider.get(),
            pathIdentifier = pathIdentifier,
        )

        val seoMainText = c1PathIdentifier?.let { pathId ->
            LoggedOutC1BannerMapping.SEO_MAIN_TEXT_MAPPING[pathId]
                ?: LoggedOutC1BannerMapping.DEFAULT_SEO_MAIN_TEXT
        }

        val mainText = if (isC1) {
            metaTags.categoryName?.let { stringTranslator.get("layout.category_page.logged_out.seo_block.c1.title", it) }
        } else {
            aiContent?.pageDescriptionTitleAiText ?: metaTags.textBlockHeader
        }

        val descriptionText = if (isC1 && seoMainText != null) {
            stringTranslator.get(seoMainText)
        } else {
            aiContent?.pageDescriptionAiText ?: metaTags.textBlock
        }

        val c1Category = c1PathIdentifier?.let { context.navigationTree.findCategoryByPathIdentifier(it) }
        val backgroundImage = c1Category?.getFirstImageByTags(listOf(C1_SEO_IMAGE_TAG))?.url
            ?.let { Image(url = it, altText = metaTags.categoryName) }

        return layoutElement.copy(
            mainText = mainText,
            descriptionText = descriptionText,
            backgroundImage = backgroundImage,
        )
    }

    private fun maybeGetSeasonalHubSeoElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val pathIdentifier = context.secondaryIdentifier ?: return null
        val category = context.navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return null

        val browseConfig = browseConfigFetcher.getComponentConfig(
            retailerToken = null,
            browseIdentifier = pathIdentifier,
            componentIdentifier = BROWSE_SEO_BLOCK_GLOBAL_RECOMMENDER,
        ) ?: return null

        val imageUrl = browseConfig.seoBlockImageUrl ?: return null
        val titleKey = browseConfig.loggedOutMainTextTranslationString ?: return null
        val descriptionKey = browseConfig.descriptionTextTranslationString ?: return null

        return layoutElement.copy(
            categoryPathIdentifier = pathIdentifier,
            mainText = stringTranslator.get(titleKey),
            descriptionText = stringTranslator.get(descriptionKey),
            backgroundImage = Image(url = imageUrl, altText = category.name),
        )
    }
}
