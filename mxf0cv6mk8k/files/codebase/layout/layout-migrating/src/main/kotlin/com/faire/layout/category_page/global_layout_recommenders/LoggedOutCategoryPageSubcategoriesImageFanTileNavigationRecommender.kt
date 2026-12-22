package com.faire.layout.category_page.global_layout_recommenders

import com.faire.attribute_name_pages.CategoryAttributeNameMatcher
import com.faire.attribute_name_pages.providers.C4ToC5MappingDynamoProviderV2
import com.faire.attribute_name_pages.providers.localizedDisplayName
import com.faire.capabilities.CapabilitiesClient
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.getRelative
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getUniqueDisplayName
import com.faire.core.protos.isC4CategoryNode
import com.faire.core.protos.isSpecialNodeBySuffix
import com.faire.core.session.CurrentUser
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.LayoutPriorities
import com.faire.layout.LayoutSetting.ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C1_TO_C2_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_TO_C3_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C3_TO_C4_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C3_TO_REAL_C4_IMAGE_FAN_NAVIGATION
import com.faire.layout.OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_TO_ATTRIBUTE_NAME_PAGE_IMAGE_FAN_NAVIGATION
import com.faire.layout.category_page.constants.RetailerCategoryPageLayoutConstants.RETAILER_CATEGORY_PAGE_IDENTIFIERS
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.layout_compiler.typedRequest
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BELOW_TITLE
import com.faire.proto.data.LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.VisualNavigationCategoryTile
import com.faire.recommendations.data_providers.TrendingC2sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.seo.C4AndC5TopImagesDynamoProvider
import com.faire.seo.ProductTypeDisplayNameResolver
import com.faire.seo.ProductTypeLinkingEligibilityChecker
import com.faire.seo.ProductTypeSlugToGroupNameCache
import com.faire.seo.support.AttributeNameAndProductTypePathUtils
import com.faire.seo.support.CanonicalUrlConstants.Companion.ATTRIBUTE_NAME_PATH
import com.faire.seo.support.CanonicalUrlConstants.Companion.PRODUCT_TYPE_PATH
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val CATEGORY_PATH_IDENTIFIER_SEPARATOR = "|"
private const val C3_TREE_LEVEL = 3
private const val C4_TREE_LEVEL = 4

// Cap the C3 → C4 and C4 → attribute-name carousels.
private const val MAX_TILES = 18

// Max images per image-fan tile, matching ImageFanTileLayoutElementDataPopulator's web cap (this recommender only
// emits WEB placeholders).
private const val MAX_IMAGES_PER_TILE = 2

/**
 * Logged-out category page image fan carousel (TWO_ROW_IMAGE_FAN_TILE_CAROUSEL): C1→C2 on C1 pages, C2→C3 on C2
 * pages, C3→C4 on C3 pages (C4s when [ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026] is on, product-type pages
 * otherwise), and C4→attribute-name pages on C4 pages (only when that setting is on).
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutCategoryPageSubcategoriesImageFanTileNavigationRecommender @Inject internal constructor(
    private val trendingC2sByC1DynamoBackendDataProvider: TrendingC2sByC1DynamoBackendDataProvider,
    private val trendingC3sByC2DynamoBackedDataProvider: TrendingC3sByC2DynamoBackedDataProvider,
    private val categoryTreeService: CategoryTreeService,
    private val loggedOutCategoryPageAiContentCache: LoggedOutCategoryPageAiContentCache,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val transactor: Transactor,
    private val productTypeLinkingEligibilityChecker: ProductTypeLinkingEligibilityChecker,
    private val productTypeSlugToGroupNameCache: ProductTypeSlugToGroupNameCache,
    private val productTypeDisplayNameResolver: ProductTypeDisplayNameResolver,
    private val c4AndC5TopImagesDynamoProvider: C4AndC5TopImagesDynamoProvider,
    private val c4ToC5MappingProvider: C4ToC5MappingDynamoProviderV2,
    private val imageQueriesProvider: ImageQueriesProvider,
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
    private val capabilitiesClient: CapabilitiesClient,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : GlobalLayoutRecommender() {
    override val config: RecommenderConfig
        get() = RecommenderConfig(
            shuffleTokens = true,
            populateTokenBasedLayoutData = true,
            // Override the default min-tile threshold (LAYOUT_ELEMENT_DATA_MIN_LIMIT = 5) since our own
            // generateC1ToC2LayoutElement / generateC2ToC3LayoutElement already return null when there
            // is no data, so any non-empty token set should be shown.
            minTileOverride = 1,
        )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> = generateBaseLayoutElements()

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return null
        val pathIdentifier = request.pathIdentifier ?: return null

        if (layoutElement.categoryPageIdentifier != pathIdentifier) {
            return null
        }

        val category = context.categoryTree.findCategoryByPathIdentifier(pathIdentifier) ?: return null
        val isC1 = RETAILER_CATEGORY_PAGE_IDENTIFIERS.contains(pathIdentifier)
        val isC2 = context.categoryTree.generalSecondLevelPathIdentifiers().contains(pathIdentifier)
        val isC3 = category.treeLevel == C3_TREE_LEVEL &&
            !category.isSpecialNodeBySuffix() &&
            request.productType == null
        val isC4 = category.isC4CategoryNode() && request.productType == null
        val isRealC4Enabled = settings.get(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026)

        val updatedLayoutElement = when {
            isC1 -> generateC1ToC2LayoutElement(layoutElement)
            isC2 -> generateC2ToC3LayoutElement(layoutElement, categoryTree = context.categoryTree)
            isC3 && isRealC4Enabled -> generateC3ToC4LayoutElement(
                layoutElement,
                context = context,
                c3Category = category,
            )
            isC3 -> {
                if (!capabilitiesClient.isLoggedOutOrRobotOrFaireWorker(context.sessionData)) return null
                generateC3ToProductTypeLayoutElement(layoutElement, context = context)
            }
            isC4 && isRealC4Enabled -> {
                // Attribute-name pages are only served to logged-out users, bots, and Faire workers (admin preview).
                if (!capabilitiesClient.isLoggedOutOrRobotOrFaireWorker(context.sessionData)) return null
                generateC4ToAttributeNameLayoutElement(layoutElement, context = context, c4Category = category)
            }
            else -> return null
        } ?: return null

        return updatedLayoutElement.copy(
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
            mainText = carouselTitle(pathIdentifier = pathIdentifier, categoryName = category.name, isC1 = isC1),
        )
    }

    /**
     * The carousel title describes the current page: the AI-generated title when one exists, otherwise a generic
     * "Explore categories" on C1 pages and "Explore more {category name} categories" on C2, C3 and C4 pages.
     */
    private fun carouselTitle(pathIdentifier: String, categoryName: String?, isC1: Boolean): String {
        val aiTitle = loggedOutCategoryPageAiContentCache.getAiContent(
            localeKey = localeKeyProvider.get(),
            pathIdentifier = pathIdentifier,
        )?.subcategoryCarouselTitleAiText
        return when {
            aiTitle != null -> aiTitle
            isC1 || categoryName == null ->
                stringTranslator.get("layout.category_page.logged_out.category_carousel_tittle")
            else -> stringTranslator.get("layout.category_page.logged_out.c2_category_carousel_title", categoryName)
        }
    }

    /** Generates one layout element placeholder per C1, C2 and C3 category page, plus one per C4 category page
     * when [ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026] is on. Placeholders are populated per request in
     * [updateOrRemoveElement]. The tree bypasses navigation criteria so C4 nodes are present regardless of the
     * calculator's context; [updateOrRemoveElement] drops placeholders for pages not in the request's category
     * tree. */
    private fun generateBaseLayoutElements(): List<LayoutElement> {
        val tree = categoryTreeService.getDefaultUnfilteredTree()
        val c2Categories = tree.generalCategories.flatMap { it.subCategories }
        val c3Categories = c2Categories.flatMap { it.subCategories }

        val c1Elements = RETAILER_CATEGORY_PAGE_IDENTIFIERS.map { pathIdentifier ->
            placeholderLayoutElement(
                pathIdentifier = pathIdentifier,
                onClickEventName = LOGGED_OUT_CATEGORY_PAGE_C1_TO_C2_IMAGE_FAN_NAVIGATION,
                priority = LayoutPriorities.C1_TO_C2_VISUAL_NAV,
            )
        }
        val c2Elements = c2Categories.mapNotNull { it.pathIdentifier }.map { pathIdentifier ->
            placeholderLayoutElement(
                pathIdentifier = pathIdentifier,
                onClickEventName = LOGGED_OUT_CATEGORY_PAGE_C2_TO_C3_IMAGE_FAN_NAVIGATION,
                priority = LayoutPriorities.C2_TO_C3_VISUAL_NAV,
            )
        }
        val c3Elements = c3Categories.mapNotNull { it.pathIdentifier }.map { pathIdentifier ->
            placeholderLayoutElement(
                pathIdentifier = pathIdentifier,
                onClickEventName = LOGGED_OUT_CATEGORY_PAGE_C3_TO_C4_IMAGE_FAN_NAVIGATION,
                priority = LayoutPriorities.C3_TO_C4_VISUAL_NAV,
            )
        }
        val c4Elements = if (settings.get(ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026)) {
            c3Categories
                .asSequence()
                .flatMap { it.subCategories }
                .filter { it.isC4CategoryNode() }
                .mapNotNull { it.pathIdentifier }
                .map { pathIdentifier ->
                    placeholderLayoutElement(
                        pathIdentifier = pathIdentifier,
                        onClickEventName = LOGGED_OUT_CATEGORY_PAGE_C4_TO_ATTRIBUTE_NAME_PAGE_IMAGE_FAN_NAVIGATION,
                        priority = LayoutPriorities.C4_TO_ATTRIBUTE_NAME_PAGE_VISUAL_NAV,
                    )
                }
                .toList()
        } else {
            listOf()
        }
        return c1Elements + c2Elements + c3Elements + c4Elements
    }

    private fun placeholderLayoutElement(
        pathIdentifier: String,
        onClickEventName: String,
        priority: Long,
    ): LayoutElement {
        return LayoutElement(
            onClickEventName = onClickEventName,
            type = TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            categoryPageIdentifier = pathIdentifier,
            retailerIdentifier = LayoutElementIdentifier.ALL,
            priority = priority,
            platform = LayoutElement.Platform.WEB,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    private fun generateC1ToC2LayoutElement(layoutElement: LayoutElement): LayoutElement? {
        val c1PathIdentifier = layoutElement.categoryPageIdentifier ?: return null
        val categoriesMap = trendingC2sByC1DynamoBackendDataProvider.getForLoggedOutRetailer(
            listOf(c1PathIdentifier),
        )
        val c2PathIdentifiers = categoriesMap[
            RetailerCategoryKey(
                retailerToken = DEFAULT_RETAILER_TOKEN,
                categoryPage = c1PathIdentifier,
            ),
        ]
        if (c2PathIdentifiers.isNullOrEmpty()) {
            return null
        }
        return layoutElement.copy(
            placement = BELOW_TITLE,
            tokens = c2PathIdentifiers.map { "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$it" },
        )
    }

    private fun generateC2ToC3LayoutElement(
        layoutElement: LayoutElement,
        categoryTree: CategoryTree,
    ): LayoutElement? {
        val categoryIdentifier = layoutElement.categoryPageIdentifier
        val c2Category by lazy { categoryIdentifier?.let { categoryTree.findCategoryByPathIdentifier(it) } }
        val c3Categories by lazy {
            categoryIdentifier?.let { c2PathId ->
                trendingC3sByC2DynamoBackedDataProvider.getTrendingC3sByC2(
                    retailerToken = null,
                    pathIdentifier = c2PathId,
                ).mapNotNull { c3PathId -> categoryTree.findCategoryByPathIdentifier(c3PathId) }
            }
        }

        if (categoryIdentifier == null ||
            c2Category == null ||
            c2Category!!.subCategories.isEmpty() ||
            c3Categories == null ||
            c3Categories!!.isEmpty()
        ) {
            return null
        }

        val c3PathIdentifiers = c3Categories!!.mapNotNull { it.pathIdentifier }
        return if (c3PathIdentifiers.isEmpty()) {
            null
        } else {
            layoutElement.copy(
                onClickEventName = LOGGED_OUT_CATEGORY_PAGE_C2_TO_C3_IMAGE_FAN_NAVIGATION,
                placement = BELOW_TITLE,
                tokens = c3PathIdentifiers.map { "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$it" },
            )
        }
    }

    /**
     * Builds the C3 → C4 (product-type) image fan carousel for a logged-out C3 page.
     *
     * Unlike the C1→C2 and C2→C3 cases, this sets [LayoutElement.layoutElementData] directly instead of emitting
     * `category:` tokens for the shared [ImageFanTileLayoutElementDataPopulator] to expand. That populator can't
     * build product-type tiles because product types are not nodes in the category/navigation tree, so they can't
     * be resolved like a `category:` token. We resolve everything the tile needs — product types, eligibility,
     * display name, CTA link, and images — and set the finished tiles on the element. Because we leave
     * [LayoutElement.tokens] empty, token-based population is skipped for this element (see
     * `LayoutElementDataConverter.shouldPopulateLayoutElementData`) and these tiles pass through unchanged. The
     * `minTileOverride = 1` carousel threshold is satisfied by the tiles
     * (`RecommenderDataFilter.filterIfInsufficientElements` counts `tokens` + `layoutElementData`).
     */
    private fun generateC3ToProductTypeLayoutElement(
        layoutElement: LayoutElement,
        context: LayoutCompilerContext,
    ): LayoutElement? {
        val c3PathIdentifier = layoutElement.categoryPageIdentifier ?: return null
        val localeKey = localeKeyProvider.get()

        val productTypes = productTypeSlugToGroupNameCache.getSlugsToGroupNames(c3PathIdentifier)
        if (productTypes.isEmpty()) return null

        // Only link product types that meet the minimum product count.
        val eligible = productTypes
            .filter { (_, groupName) ->
                productTypeLinkingEligibilityChecker.isEligibleForLinking(
                    c3PathIdentifier = c3PathIdentifier,
                    taxonomyTypeGroupName = groupName,
                    localeKey = localeKey,
                )
            }
            .map { (slug, groupName) ->
                slug to productTypeDisplayNameResolver.getProductTypeDisplayNameForGroupName(groupName, localeKey)
            }
        if (eligible.isEmpty()) return null

        val selected = eligible.take(MAX_TILES).sortedBy { (_, displayName) -> displayName }

        val c3PathCategories = fullPathCategories(context, c3PathIdentifier, C3_TREE_LEVEL) ?: return null
        val baseProductTypeUrl = categoryCtaLinkUtil.getCtaLinkUrl(c3PathCategories)
            ?.newBuilder()
            ?.addPathSegment(PRODUCT_TYPE_PATH)
            ?.build()
            ?: return null

        val imageFanTiles = toImageFanTiles(
            selected.map { (slug, displayName) ->
                ImageFanTileTarget(
                    translatedDisplayName = displayName,
                    categoryPathIdentifier = CategoryAttributeNameMatcher.toProductTypePathIdentifier(
                        c3PathIdentifier,
                        slug,
                    ),
                    ctaLink = baseProductTypeUrl.newBuilder().addPathSegment(slug).build().getRelative(),
                )
            },
        )

        return layoutElement.copy(
            placement = BELOW_TITLE,
            layoutElementData = imageFanTiles,
        )
    }

    /**
     * Builds the C3 → C4 image fan carousel from the C3's C4 category-tree children (used when
     * [ENABLE_REAL_C4_FOR_LOGGED_OUT_FAN_TILES_261026] is on, in place of the product-type carousel). C4 nodes carry
     * no curated images, so as with the product-type carousel the tiles are set on [LayoutElement.layoutElementData]
     * directly with images from [C4AndC5TopImagesDynamoProvider] keyed by the C4 path identifier (see
     * [generateC3ToProductTypeLayoutElement] for why token-based population is bypassed). Returns null when the C3
     * has no eligible C4 children.
     */
    private fun generateC3ToC4LayoutElement(
        layoutElement: LayoutElement,
        context: LayoutCompilerContext,
        c3Category: Category,
    ): LayoutElement? {
        val c3PathIdentifier = c3Category.pathIdentifier ?: return null

        val c4Children = c3Category.subCategories.filter { it.isC4CategoryNode() && it.urlId != null }
        if (c4Children.isEmpty()) return null

        val selected = c4Children.take(MAX_TILES).sortedBy { it.getUniqueDisplayName() }

        val c3PathCategories = fullPathCategories(context, c3PathIdentifier, C3_TREE_LEVEL) ?: return null
        val imageFanTiles = toImageFanTiles(
            selected.mapNotNull { c4 ->
                val c4PathIdentifier = c4.pathIdentifier ?: return@mapNotNull null
                val ctaLink = categoryCtaLinkUtil.getCtaLinkUrl(c3PathCategories + c4) ?: return@mapNotNull null
                ImageFanTileTarget(
                    translatedDisplayName = c4.getUniqueDisplayName(),
                    categoryPathIdentifier = c4PathIdentifier,
                    ctaLink = ctaLink.getRelative(),
                )
            },
        )
        if (imageFanTiles.isEmpty()) return null

        return layoutElement.copy(
            onClickEventName = LOGGED_OUT_CATEGORY_PAGE_C3_TO_REAL_C4_IMAGE_FAN_NAVIGATION,
            placement = BELOW_TITLE,
            layoutElementData = imageFanTiles,
        )
    }

    /**
     * Builds the C4 → attribute-name image fan carousel for a logged-out C4 page. The attribute names come from
     * [C4ToC5MappingDynamoProviderV2] keyed by the C4 path identifier. The tile label is the localized
     * attribute-name display name, while the URL segment and image lookup use the English-derived slug (matching
     * RefreshCategoryAttributeNameImagesJobHandler); images come from [C4AndC5TopImagesDynamoProvider] keyed by the
     * attribute-name page path identifier. As with C3 → C4 the tiles are set on [LayoutElement.layoutElementData]
     * directly (see [generateC3ToProductTypeLayoutElement] for why token-based population is bypassed).
     */
    private fun generateC4ToAttributeNameLayoutElement(
        layoutElement: LayoutElement,
        context: LayoutCompilerContext,
        c4Category: Category,
    ): LayoutElement? {
        val c4PathIdentifier = c4Category.pathIdentifier ?: return null
        val localeKey = localeKeyProvider.get()

        val attributeNames = c4ToC5MappingProvider.getC4ToC5Mapping(c4PathIdentifier)?.relatedC5s.orEmpty()
        if (attributeNames.isEmpty()) return null

        val c4PathCategories = fullPathCategories(context, c4PathIdentifier, C4_TREE_LEVEL) ?: return null
        val baseAttributeNameUrl = categoryCtaLinkUtil.getCtaLinkUrl(c4PathCategories)
            ?.newBuilder()
            ?.addPathSegment(ATTRIBUTE_NAME_PATH)
            ?.build()
            ?: return null

        // Sort by the displayed name so the tiles render in a consistent order across page reloads.
        val imageFanTiles = toImageFanTiles(
            attributeNames
                .asSequence()
                .take(MAX_TILES)
                .map { attributeName ->
                    attributeName.localizedDisplayName(localeKey) to
                        AttributeNameAndProductTypePathUtils.toSlug(attributeName.displayName).lowercase()
                }
                .sortedBy { (displayName, _) -> displayName }
                .map { (displayName, slug) ->
                    ImageFanTileTarget(
                        translatedDisplayName = displayName,
                        categoryPathIdentifier = attributeNamePathIdentifier(c4PathIdentifier, slug),
                        ctaLink = baseAttributeNameUrl.newBuilder().addPathSegment(slug).build().getRelative(),
                    )
                }
                .toList(),
        )

        return layoutElement.copy(
            placement = BELOW_TITLE,
            layoutElementData = imageFanTiles,
        )
    }

    /**
     * Returns the C1→…→[pathIdentifier] category chain, or null unless it is exactly [depth] levels deep and
     * every level has a urlId; otherwise getCategoryPageUrl would build a shortened URL and every CTA would link
     * under the wrong category.
     */
    private fun fullPathCategories(
        context: LayoutCompilerContext,
        pathIdentifier: String,
        depth: Int,
    ): List<Category>? {
        return context.categoryTree.findPathCategoriesByPathIdentifier(pathIdentifier)
            .takeIf { categories -> categories.size == depth && categories.all { it.urlId != null } }
    }

    private fun toImageFanTiles(targets: List<ImageFanTileTarget>): List<LayoutElementData> {
        val imageTokensByCategoryPathIdentifier = c4AndC5TopImagesDynamoProvider
            .get(targets.map { it.categoryPathIdentifier })
            // Fetch one spare token per tile so a since-deleted image can be backfilled by the next-ranked one.
            .mapValues { (_, imageTokens) -> imageTokens.take(MAX_IMAGES_PER_TILE + 1) }
        val imagesByTokenId = resolveImagesByTokenId(
            imageTokensByCategoryPathIdentifier.values.flatten().map { it.id },
        )

        return targets.map { target ->
            LayoutElementData(
                imageFanTile = LayoutElementImageFanTile(
                    ctaLink = target.ctaLink,
                    images = imageTokensByCategoryPathIdentifier[target.categoryPathIdentifier].orEmpty()
                        .asSequence()
                        .mapNotNull { imagesByTokenId[it.id] }
                        .take(MAX_IMAGES_PER_TILE)
                        .toList(),
                    visualNavigationCategoryTile = VisualNavigationCategoryTile(
                        name = target.translatedDisplayName,
                        categoryPathIdentifier = target.categoryPathIdentifier,
                        subtitle = null,
                    ),
                ),
            )
        }
    }

    private fun resolveImagesByTokenId(imageTokenIds: List<String>): Map<String, Image> {
        val distinctTokenIds = imageTokenIds.distinct()
        if (distinctTokenIds.isEmpty()) return mapOf()
        return transactor.callReplicaReadOnly { session ->
            imageQueriesProvider.findByTokens(session, distinctTokenIds)
                .mapNotNull { image -> image.token?.let { token -> token to image } }
                .toMap()
        }
    }

    private fun attributeNamePathIdentifier(c4PathIdentifier: String, attributeNameSlug: String): String {
        return "$c4PathIdentifier$CATEGORY_PATH_IDENTIFIER_SEPARATOR$attributeNameSlug"
    }

    private data class ImageFanTileTarget(
        val translatedDisplayName: String,
        val categoryPathIdentifier: String,
        val ctaLink: String,
    )
}
