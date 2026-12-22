package com.faire.layout.top_reordered

import com.faire.api.ApiException.Companion.notFound
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_MIN_PRODUCTS
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PAGE_SIZE
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PAGE_XP_260924
import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PUBLIC_ENABLED_260924
import com.faire.badges.top_reordered.SalesInsightTier
import com.faire.badges.top_reordered.TopReorderedCategory
import com.faire.badges.top_reordered.TopReorderedCategoryResolver
import com.faire.badges.top_reordered.TopReorderedCategorySnapshot
import com.faire.badges.top_reordered.TopReorderedCategorySnapshotProvider
import com.faire.badges.top_reordered.TopReorderedRankedProduct
import com.faire.badges.top_reordered.TopReorderedRankedProductsProvider
import com.faire.category.CategoryTreeService
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.getOrDefault
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.tiles.TileService
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.Header
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.PageState
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.RankedProduct
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.UnavailableReason
import com.faire.layout.top_reordered.ReorderTierMapper.toReorderTier
import com.faire.layout.top_reordered.TopReorderedProductsRequestParser.MAX_PAGE_SIZE
import com.faire.layout.top_reordered.TopReorderedProductsResponseMetric.Labels
import com.faire.layout.top_reordered.TopReorderedProductsResponseMetric.PageBucket
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.StringTranslator
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.PaginationData
import com.faire.proto.data.TextStyleType.LABEL
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val IMPRESSION_PATH = "layout-top-reordered-products"

@Singleton
internal class TopReorderedProductsFetcher @Inject constructor(
    private val categoryTreeService: CategoryTreeService,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val topReorderedCategorySnapshotProvider: TopReorderedCategorySnapshotProvider,
    private val topReorderedRankedProductsProvider: TopReorderedRankedProductsProvider,
    private val topReorderedCategoryHeaderResolver: TopReorderedCategoryHeaderResolver,
    private val tileService: TileService,
    private val impressionsRecorder: ImpressionsRecorder,
    private val stringTranslator: StringTranslator,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
) {
    fun fetch(
        request: GetTopReorderedProductsRequest,
        query: TopReorderedProductsQuery,
    ): GetTopReorderedProductsResponse {
        val categoryTree = categoryTreeService.getTree(countryOverride = userSessionLocationProvider.getOrDefault().country)
        val category = TopReorderedCategoryResolver.resolveByUrlIds(categoryTree, query.c1UrlId, query.c2UrlId) ?: throw notFound()
        val requestId = ImpressionsRecorder.generateRequestId()

        if (!isEnabledForSession()) {
            return unavailable(UnavailableReason.NOT_ENABLED, requestId = requestId)
        }

        val header = topReorderedCategoryHeaderResolver.resolve(category)
        val snapshot = topReorderedCategorySnapshotProvider.getSnapshots(listOf(category.pathIdentifier))[category.pathIdentifier]
        if (snapshot == null || snapshot.countTop20 == 0L) {
            return unavailable(UnavailableReason.NO_DATA, requestId = requestId, header = header, snapshot = snapshot)
        }
        if (snapshot.countTop20 < settings.get(TOP_REORDERED_LIST_MIN_PRODUCTS)) {
            return unavailable(UnavailableReason.BELOW_MINIMUM_SIZE, requestId = requestId, header = header, snapshot = snapshot)
        }

        return available(request, query, category, header, snapshot, requestId)
    }

    private fun isEnabledForSession(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: return settings.get(TOP_REORDERED_LIST_PUBLIC_ENABLED_260924)
        return settings.get(retailerSessionData, TOP_REORDERED_LIST_PAGE_XP_260924)
    }

    private fun available(
        request: GetTopReorderedProductsRequest,
        query: TopReorderedProductsQuery,
        category: TopReorderedCategory,
        header: Header,
        snapshot: TopReorderedCategorySnapshot,
        requestId: String,
    ): GetTopReorderedProductsResponse {
        val pageSize = query.pageSize ?: settings.get(TOP_REORDERED_LIST_PAGE_SIZE).coerceIn(1L, MAX_PAGE_SIZE)
        val totalResults = snapshot.countTop20
        val pageCount = (totalResults + pageSize - 1) / pageSize
        val ranks = if (query.pageNumber > pageCount) {
            LongRange.EMPTY
        } else {
            (query.pageNumber - 1) * pageSize + 1..minOf(query.pageNumber * pageSize, totalResults)
        }

        val rankedProducts = topReorderedRankedProductsProvider.getRankedProducts(
            categoryPathIdentifier = category.pathIdentifier,
            runId = snapshot.runId,
            ranks = ranks,
        )
        val tileResults = hydrate(rankedProducts)
        recordImpressions(request, requestId, rankedProducts, tileResults)

        val tilesByProductToken = tileResults.productTiles.associateBy { it.product?.token }
        val products = rankedProducts.mapNotNull { rankedProduct ->
            tilesByProductToken[rankedProduct.productToken.id]?.let { tile -> toRankedProduct(rankedProduct, tile) }
        }
        TopReorderedHydrationDropoutMetric.record((rankedProducts.size - products.size).toLong())

        val shownBrandTokens = products.mapNotNullTo(mutableSetOf()) { it.tile?.product?.brandToken }
        val response = GetTopReorderedProductsResponse(
            pageState = PageState.AVAILABLE,
            header_ = header,
            products = products,
            brandsByToken = tileResults.brands
                .filterKeys { it in shownBrandTokens }
                .mapValues { (_, brand) -> minimalBrand(brand) },
            pagination = PaginationData(
                pageNumber = query.pageNumber,
                pageSize = pageSize,
                pageCount = pageCount,
                totalResults = totalResults,
            ),
            dataAsOf = snapshot.dataAsOf,
            requestId = requestId,
        )
        recordResponse(response, query.pageNumber)
        return response
    }

    private fun hydrate(rankedProducts: List<TopReorderedRankedProduct>): ProductTileServiceResults =
        tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = rankedProducts.map { it.productToken.id },
            displayPage = ComponentDisplayPage.CATEGORY_PAGE,
            renderingConfig = LegacyRenderingConfig.TOP_REORDERED_LIST,
            filterRestrictedProducts = true,
        )

    private fun recordImpressions(
        request: GetTopReorderedProductsRequest,
        requestId: String,
        rankedProducts: List<TopReorderedRankedProduct>,
        tileResults: ProductTileServiceResults,
    ) {
        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = IMPRESSION_PATH,
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = ProductSurfaceContainer.TOP_PRODUCTS_REORDERED_LIST,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        )
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = null,
            tiles = tileResults.productTiles,
            brandsByToken = tileResults.brands,
            overridePositionsByImpressionId = rankPositionsByImpressionId(rankedProducts, tileResults.productTiles),
            productSurfaceContainer = ProductSurfaceContainer.TOP_PRODUCTS_REORDERED_LIST,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
    }

    private fun rankPositionsByImpressionId(
        rankedProducts: List<TopReorderedRankedProduct>,
        tiles: List<LeanProductTile>,
    ): Map<String, Int> {
        val ranksByProductToken = rankedProducts.associate { it.productToken.id to it.rank }
        return tiles.mapNotNull { tile ->
            val impressionId = tile.product?.impressionId ?: return@mapNotNull null
            val rank = ranksByProductToken[tile.product?.token] ?: return@mapNotNull null
            impressionId to rank.toInt()
        }.toMap()
    }

    private fun toRankedProduct(rankedProduct: TopReorderedRankedProduct, tile: LeanProductTile): RankedProduct {
        val tier = SalesInsightTier.forPercentile(rankedProduct.reorderRatePercentile)
        return RankedProduct(
            rank = rankedProduct.rank,
            rankLabel = TopReorderedRichText.richText(stringTranslator.get("layout.top_reordered.rank_label", rankedProduct.rank), LABEL),
            tier = tier?.toReorderTier(),
            tierLabel = tier?.let {
                TopReorderedRichText.richText(stringTranslator.get("layout.top_reordered.tier_chip_label", it.percent), LABEL)
            },
            shortTierLabel = tier?.let {
                TopReorderedRichText.richText(stringTranslator.get("layout.top_reordered.short_tier_chip_label", it.percent), LABEL)
            },
            tile = tile.copy(availabilityInfo = null),
        )
    }

    private fun minimalBrand(brand: LeanProductTile.Brand): LeanProductTile.Brand = LeanProductTile.Brand(
        token = brand.token,
        name = brand.name,
        minimumOrderAmount = brand.minimumOrderAmount,
    )

    private fun unavailable(
        reason: UnavailableReason,
        requestId: String,
        header: Header? = null,
        snapshot: TopReorderedCategorySnapshot? = null,
    ): GetTopReorderedProductsResponse {
        val response = GetTopReorderedProductsResponse(
            pageState = PageState.UNAVAILABLE,
            unavailableReason = reason,
            header_ = header,
            dataAsOf = snapshot?.dataAsOf,
            requestId = requestId,
        )
        recordResponse(response, pageNumber = null)
        return response
    }

    private fun recordResponse(response: GetTopReorderedProductsResponse, pageNumber: Long?) {
        TopReorderedProductsResponseMetric.increment(
            Labels.PAGE_STATE withValue (response.pageState ?: PageState.PAGE_STATE_UNKNOWN),
            Labels.UNAVAILABLE_REASON withValue response.unavailableReason,
            Labels.PAGE_BUCKET withValue pageNumber?.let(PageBucket::of),
        )
    }
}
