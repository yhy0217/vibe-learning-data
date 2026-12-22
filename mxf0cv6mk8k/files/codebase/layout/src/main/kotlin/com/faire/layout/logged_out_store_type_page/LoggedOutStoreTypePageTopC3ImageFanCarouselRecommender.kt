package com.faire.layout.logged_out_store_type_page

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.TOP
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.recommendations.data_providers.TrendingC3sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.seo.category_meta_tags.lowercaseWhenNotGerman
import com.faire.taxonomy.GoogleStoreTypeCategoryMappingProvider
import com.faire.taxonomy.GoogleStoreTypeTopC1Resolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C1_LEVEL = "C1"
private val logger = Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS)

/**
 * Contributes the logged-out store-type page C1→C3 visual navigation carousel
 * ([TWO_ROW_IMAGE_FAN_TILE_CAROUSEL]), matching the logged-out category page C2→C3 fan tile pattern.
 *
 * [GoogleStoreTypeTopC1Resolver.findTopC1Category] returns the highest-ranked C1 mapped to the store type
 * that exists on the page's navigation tree; its category **path identifier** (e.g. `food_drink`) keys the
 * `trending_c3s_by_c1` lookup.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageTopC3ImageFanCarouselRecommender @Inject internal constructor(
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
    private val googleStoreTypeCategoryMappingProvider: GoogleStoreTypeCategoryMappingProvider,
    private val googleStoreTypeTopC1Resolver: GoogleStoreTypeTopC1Resolver,
    private val stringTranslator: StringTranslator,
    private val trendingC3sByC1DynamoBackendDataProvider: TrendingC3sByC1DynamoBackendDataProvider,
) : GlobalLayoutRecommender() {
    /** One featured tile plus an eight-tile grid on the logged-out store-type page design. */
    internal companion object {
        const val MAX_C3_TILES = 9
    }

    override val config = RecommenderConfig(
        populateTokenBasedLayoutData = true,
        minTileOverride = 1,
        shuffleTokens = false,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
                placement = TOP,
                platform = WEB,
                priority = LayoutPriorities.LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL,
                onClickEventName = OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<LoggedOutStoreTypePageLayoutRequest>()
        if (request == null) {
            logRemoval(
                reason = "unexpected request type",
                metadata = removalLogMetadata(
                    context = context,
                    extra = mapOf("requestType" to (context.request?.javaClass?.simpleName ?: "null")),
                ),
            )
            return null
        }
        val slug = request.googleStoreTypeSlug?.takeIf { it.isNotBlank() }
        if (slug == null) {
            logRemoval(
                reason = "missing store type slug",
                metadata = removalLogMetadata(
                    context = context,
                    extra = mapOf(
                        "slugMissingReason" to if (request.googleStoreTypeSlug == null) "null" else "blank",
                    ),
                ),
            )
            return null
        }
        val googleStoreType = context.loggedOutGoogleStoreType
        if (googleStoreType == null) {
            logRemoval(
                reason = "slug did not resolve to a Google store type",
                metadata = removalLogMetadata(context = context, googleStoreTypeSlug = slug),
            )
            return null
        }

        val mappedC1s = googleStoreTypeCategoryMappingProvider.getAllCategoriesForStoreTypeAndLevel(
            googleStoreType,
            C1_LEVEL,
        )
        if (mappedC1s.isEmpty()) {
            logRemoval(
                reason = "no mapped C1 navigation path",
                metadata = removalLogMetadata(
                    context = context,
                    googleStoreTypeSlug = slug,
                    googleStoreType = googleStoreType,
                ),
            )
            return null
        }
        val topC1CategoryPathIdentifier = googleStoreTypeTopC1Resolver
            .findTopC1Category(googleStoreType, context.navigationTree)
            ?.pathIdentifier
            ?.takeIf { it.isNotBlank() }
        if (topC1CategoryPathIdentifier == null) {
            logRemoval(
                reason = "mapped C1 missing from navigation tree",
                metadata = removalLogMetadata(
                    context = context,
                    googleStoreTypeSlug = slug,
                    googleStoreType = googleStoreType,
                    extra = mapOf("mappedC1s" to mappedC1s),
                ),
            )
            return null
        }

        val dynamoTrendingC3PathIdentifiers = trendingC3sByC1DynamoBackendDataProvider.getForLoggedOutRetailer(
            listOf(topC1CategoryPathIdentifier),
        )[
            TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey(
                retailerToken = DEFAULT_RETAILER_TOKEN,
                categoryPage = topC1CategoryPathIdentifier,
            ),
        ].orEmpty()
        if (dynamoTrendingC3PathIdentifiers.isEmpty()) {
            logRemoval(
                reason = "no trending C3 path identifiers in Dynamo",
                metadata = removalLogMetadata(
                    context = context,
                    googleStoreTypeSlug = slug,
                    googleStoreType = googleStoreType,
                    categoryPathIdentifier = topC1CategoryPathIdentifier,
                    extra = mapOf("retailerToken" to DEFAULT_RETAILER_TOKEN),
                ),
            )
            return null
        }

        val c3PathIdentifiers = dynamoTrendingC3PathIdentifiers.asSequence()
            .mapNotNull { pathIdentifier ->
                context.navigationTree.findCategoryByPathIdentifier(pathIdentifier)?.pathIdentifier
            }
            .distinct()
            .take(MAX_C3_TILES)
            .toList()

        if (c3PathIdentifiers.isEmpty()) {
            logRemoval(
                reason = "no trending C3s resolved in navigation tree",
                metadata = removalLogMetadata(
                    context = context,
                    googleStoreTypeSlug = slug,
                    googleStoreType = googleStoreType,
                    categoryPathIdentifier = topC1CategoryPathIdentifier,
                    extra = mapOf(
                        "dynamoTrendingC3Count" to dynamoTrendingC3PathIdentifiers.size,
                        "sampleDynamoTrendingC3PathIdentifiers" to dynamoTrendingC3PathIdentifiers.take(3),
                    ),
                ),
            )
            return null
        }

        val displayName = googleStoreTypeSlugResolver.findLocalizedDisplayName(
            slug = slug,
            localeKey = context.localeKey,
        )
        if (displayName == null) {
            logRemoval(
                reason = "missing localized store type display name",
                metadata = removalLogMetadata(
                    context = context,
                    googleStoreTypeSlug = slug,
                    googleStoreType = googleStoreType,
                    categoryPathIdentifier = topC1CategoryPathIdentifier,
                ),
            )
            return null
        }

        val mainText = stringTranslator.get(
            "layout.logged_out_store_type_page.top_c3_carousel.title",
            mapOf("storeTypeName" to displayName.lowercaseWhenNotGerman(context.localeKey)),
        )

        return layoutElement.copy(
            mainText = mainText,
            categoryPageIdentifier = topC1CategoryPathIdentifier,
            secondaryIdentifier = slug,
            tokens = c3PathIdentifiers.map { "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$it" },
        )
    }

    private fun logRemoval(reason: String, metadata: Map<String, Any>) {
        logger.warn("TopC3Carousel: removed — $reason", metadata)
    }

    private fun removalLogMetadata(
        context: LayoutCompilerContext,
        googleStoreTypeSlug: String? = null,
        googleStoreType: String? = null,
        categoryPathIdentifier: String? = null,
        extra: Map<String, Any> = mapOf(),
    ): Map<String, Any> {
        return buildMap {
            put("localeKey", context.localeKey)
            googleStoreTypeSlug?.let { put("googleStoreTypeSlug", it) }
            googleStoreType?.let { put("googleStoreType", it) }
            categoryPathIdentifier?.let { put("categoryPathIdentifier", it) }
            putAll(extra)
        }
    }
}
