package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.attribute_name_pages.CategoryAttributeNameMatcher
import com.faire.browse.algotorial.util.HexColor
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getUniqueDisplayName
import com.faire.core.session.CurrentUser
import com.faire.layout.OnClickEventNames
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.seo.ProductTypeDisplayNameResolver
import com.faire.seo.ProductTypeFilterKeyResolver
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.lowercaseWhenNotGerman
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * The frontend collage (`C4ProductMosaic`) places exactly 12 ranked images: 3 columns of 4 on desktop, 2 columns of
 * 6 on tablet and 2 rows of 6 on mobile. 12 is the smallest count that fills every track in all three layouts.
 *
 * With fewer images the frontend skips the missing ranks, so tracks end up uneven (10 images split 3/4/3 on desktop
 * and 4/6 on tablet) and repeat sooner. Lowering this needs a matching change to the frontend rank layout. Pages
 * below the minimum show the text header instead of the collage.
 */
private const val MIN_PRODUCT_COLLAGE_IMAGES = 12
private const val BACKGROUND_COLOR = "#EDECE2"

private val logger = Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS)
private val slowLogger = SlowLogger(logger)

private enum class RemovalReason {
    NOT_PRODUCT_TYPE_PAGE,
    TOO_FEW_COLLAGE_IMAGES,
    EXPERIMENT_NOT_ENABLED,
}

/**
 * TODO(kavan): update this to only work for real C4, not fake C4 (C3 pathIdentifier + productType slug).
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryC4HeroBannerRecommender @Inject internal constructor(
    private val categoryMetaTagsFetcher: CategoryMetaTagsFetcher,
    private val productTypeFilterKeyResolver: ProductTypeFilterKeyResolver,
    private val loggedOutCategoryBannerHelper: LoggedOutCategoryBannerHelper,
    private val stringTranslator: StringTranslator,
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val productTypeDisplayNameResolver: ProductTypeDisplayNameResolver,
    private val loggedOutC4HeroProductCollageImagesResolver: LoggedOutC4HeroProductCollageImagesResolver,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.MARKETING_BANNER,
                placement = LayoutElement.Placement.ABOVE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val categoryPathIdentifier = request.pathIdentifier ?: return null
        if (request.attributeNameSlug != null) {
            return null
        }
        val localeKey = localeKeyProvider.get()
        val productTypeSlug = request.productType
        val displayName: String
        val imagesPathIdentifier: String
        if (productTypeSlug != null) {
            if (!loggedOutCategoryBannerHelper.isProductTypePage(
                    pathIdentifier = categoryPathIdentifier,
                    productType = productTypeSlug,
                    categoryTree = context.categoryTree,
                )
            ) {
                logRemoval(RemovalReason.NOT_PRODUCT_TYPE_PAGE, categoryPathIdentifier, productTypeSlug)
                return null
            }
            displayName = productTypeDisplayNameResolver.getProductTypeDisplayNameForSlug(
                c3PathIdentifier = categoryPathIdentifier,
                productTypeSlug = productTypeSlug,
                localeKey = localeKey,
            ) ?: productTypeSlug.lowercase().replace("-", " ")
            imagesPathIdentifier = CategoryAttributeNameMatcher.toProductTypePathIdentifier(
                categoryPathIdentifier,
                productTypeSlug,
            )
        } else {
            val c4Category = loggedOutCategoryBannerHelper.findC4Category(
                pathIdentifier = categoryPathIdentifier,
                categoryTree = context.categoryTree,
            ) ?: return null
            if (!c4CategoryTreeNodesVisibilityResolver.isEnabled()) {
                return null
            }
            displayName = c4Category.getUniqueDisplayName()
            imagesPathIdentifier = categoryPathIdentifier
        }

        val images = loggedOutC4HeroProductCollageImagesResolver.resolve(imagesPathIdentifier)
        if (images.size < MIN_PRODUCT_COLLAGE_IMAGES) {
            logRemoval(RemovalReason.TOO_FEW_COLLAGE_IMAGES, categoryPathIdentifier, productTypeSlug, images.size)
            return null
        }

        if (!loggedOutCategoryBannerHelper.isC4HeroProductGridEnabledAndRecordAssignment(context)) {
            logRemoval(RemovalReason.EXPERIMENT_NOT_ENABLED, categoryPathIdentifier, productTypeSlug)
            return null
        }

        val navigationPath = context.navigationTree.findNavigationPath(categoryPathIdentifier)
        val productTypeFilterKey = productTypeSlug?.let { slug ->
            productTypeFilterKeyResolver.resolveFilterKeyForCategory(navigationPath, slug)
        }
        val filterKeys = listOfNotNull(productTypeFilterKey) +
            request.filterKeys +
            listOf(NAVIGATION_PATH_PREFIX + navigationPath)
        val categoryMetadata = categoryMetaTagsFetcher.getCategoryMetadata(
            filterKeys = filterKeys,
            localeKey = context.localeKey,
            navigationTree = context.navigationTree,
        )
        val descriptionText = loggedOutCategoryPageAiContentCache.getAiContent(
            pathIdentifier = categoryPathIdentifier,
            localeKey = localeKey,
        )?.subtitleAiText ?: stringTranslator.get(
            "layout.category_page.logged_out.c2_hero_banner.description",
            displayName.lowercaseWhenNotGerman(localeKey),
        )

        return layoutElement.copy(
            categoryPageIdentifier = categoryPathIdentifier,
            mainText = categoryMetaTagsFetcher.getH1(categoryMetadata),
            descriptionText = descriptionText,
            backgroundColor = BACKGROUND_COLOR,
            mainTextColor = HexColor.WHITE.hexcode,
            images = images,
            onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER,
        )
    }

    private fun logRemoval(
        reason: RemovalReason,
        pathIdentifier: String,
        productType: String?,
        imageCount: Int? = null,
    ) {
        slowLogger.info(
            key = "logged-out-c4-hero-banner-removal-${reason.name}",
            messageSupplier = { "Logged out C4 hero banner removed" },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    buildMap {
                        put("removalReason", reason.name)
                        put("pathIdentifier", pathIdentifier)
                        productType?.let { put("productType", it) }
                        imageCount?.let { put("imageCount", it) }
                    },
                )
            },
        )
    }
}
