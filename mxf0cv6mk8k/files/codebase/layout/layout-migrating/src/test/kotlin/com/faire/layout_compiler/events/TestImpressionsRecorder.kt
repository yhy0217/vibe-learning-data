package com.faire.layout_compiler.events

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.OUTGOING_EMAIL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.email.EmailTemplate
import com.faire.email_renderer.templates.EmailCarousel
import com.faire.events.BrandImpression
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionRequestFilter
import com.faire.events.ImpressionsRecorder
import com.faire.events.ImpressionsRecorder.RecordedImpressionRequest
import com.faire.events.LayoutElementImpression
import com.faire.events.RecordableProductTile
import com.faire.events.RequestDataClass
import com.faire.events.SuggestionImpression
import com.faire.proto.data.BrandReview
import com.faire.proto.data.BrandTile
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LeanBrandTile
import com.faire.proto.data.ProductReview
import com.faire.proto.data.SearchFlashSale
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.Surface
import com.squareup.wire.Message

internal class TestImpressionsRecorder : ImpressionsRecorder {
    data class ProductTilesCall(
        val tiles: List<RecordableProductTile>,
        val recordedImpressionRequest: RecordedImpressionRequest?,
        val containerName: String?,
        val overridePositionsByImpressionId: Map<String, Int>,
        val productSurfaceContainer: ProductSurfaceContainer?,
        val productContainerVariant: ProductContainerVariant?,
        val postSlottingCandidateSetIdByImpressionId: Map<String, String>,
    ) {
        fun productPositions(): List<Int> {
            return tiles.mapIndexed { index, tile ->
                overridePositionsByImpressionId[tile.impressionId] ?: (index + 1)
            }
        }

        fun positionsByImpressionId(): List<Pair<String, Int>> {
            return tiles.zip(productPositions()).mapNotNull { (tile, position) ->
                tile.impressionId?.let { it to position }
            }
        }
    }

    val productTilesCalls = mutableListOf<ProductTilesCall>()
    val storeImpressionRequestCalls = mutableListOf<Pair<String, String>>() // (path, requestId)
    val storedComponentContainerData = mutableListOf<ComponentContainerData>()
    val storedCachedRequestIds = mutableListOf<String?>()
    val layoutImpressionCalls = mutableListOf<LayoutElementImpression>()
    val brandImpressions = mutableListOf<BrandImpression>()

    fun positionsForPath(path: String): List<Pair<String, Int>> {
        return productTilesCalls
            .filter { it.recordedImpressionRequest?.path == path }
            .flatMap { it.positionsByImpressionId() }
    }

    fun positionsByImpressionId(): Map<String, Int> {
        return productTilesCalls.flatMap { it.positionsByImpressionId() }.toMap()
    }

    override fun recordProductTileImpressions(
        tiles: List<RecordableProductTile>,
        recordedImpressionRequest: RecordedImpressionRequest?,
        containerName: String?,
        overridePositionsByImpressionId: Map<String, Int>,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
        originatingDataFetchIdByImpressionId: Map<String, String>,
        originatingDataFetchV2IdByImpressionId: Map<String, String>,
        postSlottingCandidateSetIdByImpressionId: Map<String, String>,
    ) {
        productTilesCalls.add(
            ProductTilesCall(
                tiles = tiles,
                recordedImpressionRequest = recordedImpressionRequest,
                containerName = containerName,
                overridePositionsByImpressionId = overridePositionsByImpressionId,
                productSurfaceContainer = productSurfaceContainer,
                productContainerVariant = productContainerVariant,
                postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
            ),
        )
    }

    override fun storeImpressionRequest(
        request: Message<*, *>?,
        path: String,
        requestId: String,
        cachedRequestId: String?,
        resultSetId: String?,
        componentContainerData: List<ComponentContainerData>,
        rootDataFetchId: String?,
        serviceDataFetchId: String?,
    ): RecordedImpressionRequest {
        storeImpressionRequestCalls.add(path to requestId)
        storedComponentContainerData.addAll(componentContainerData)
        storedCachedRequestIds.add(cachedRequestId)
        return RecordedImpressionRequest(
            path = path,
            requestId = requestId,
            cachedRequestId = cachedRequestId,
            resultSetId = resultSetId,
            rootDataFetchId = rootDataFetchId,
            serviceDataFetchId = serviceDataFetchId,
        )
    }

    // All other methods are no-ops for this test
    override fun recordFlashSales(
        flashSales: Collection<SearchFlashSale>,
        request: Message<*, *>?,
        path: String,
        requestId: String,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
    ) = Unit

    override fun recordFlashSaleEmailImpression(
        outgoingEmailToken: Token<OUTGOING_EMAIL>,
        flashSales: Map<Token<FLASH_SALE>, Token<BRAND>>,
        retailerToken: Token<RETAILER>?,
    ) = Unit

    override fun recordBrandEmailImpression(
        outgoingEmailToken: Token<OUTGOING_EMAIL>,
        emailTemplate: EmailTemplate,
        brandTokens: List<Token<BRAND>>,
        retailerToken: Token<RETAILER>?,
    ) = Unit

    override fun recordProductEmailImpression(
        outgoingEmailToken: Token<OUTGOING_EMAIL>,
        emailTemplate: EmailTemplate,
        productTokens: List<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>?,
    ) = Unit

    override fun filterAndRecordBrandImpressions(brandImpressions: List<BrandImpression>) {
        this.brandImpressions.addAll(brandImpressions)
    }

    override fun recordBrandImpressions(brandImpressions: List<BrandImpression>) = Unit

    override fun recordBrandTiles(
        recordedImpressionRequest: RecordedImpressionRequest?,
        containerName: String?,
        brandTiles: List<BrandTile>,
        brandSurfaceContainer: BrandSurfaceContainer?,
        brandContainerVariant: BrandContainerVariant?,
    ) = Unit

    override fun recordBrandTokenImpressions(
        recordedImpressionRequest: RecordedImpressionRequest?,
        containerName: String?,
        brandTokensToImpressionIds: List<Pair<Token<BRAND>, String?>>,
        brandSurfaceContainer: BrandSurfaceContainer?,
        brandContainerVariant: BrandContainerVariant?,
    ) = Unit

    override fun recordContainerOrdering(
        recordedImpressionRequest: RecordedImpressionRequest?,
        pageNumber: Int,
        surface: Surface,
        viewLayout: ViewLayout,
    ) = Unit

    override fun recordContainerOrdering(
        recordedImpressionRequest: RecordedImpressionRequest?,
        pageNumber: Int,
        surface: Surface,
        layoutComponents: LayoutComponents,
    ) = Unit

    override fun populateImpressionIdsForBrandTiles(
        brandTiles: Collection<BrandTile>,
    ): List<BrandTile> = brandTiles.toList()

    override fun populateImpressionIdsForLeanBrandTiles(
        brandTiles: Collection<LeanBrandTile>,
    ): List<LeanBrandTile> = brandTiles.toList()

    override fun storeImpressionRequest(
        request: RequestDataClass,
        path: String,
        requestId: String,
        cachedRequestId: String?,
        resultSetId: String?,
        componentContainerData: List<ComponentContainerData>,
        rootDataFetchId: String?,
        serviceDataFetchId: String?,
    ): RecordedImpressionRequest {
        storeImpressionRequestCalls.add(path to requestId)
        return RecordedImpressionRequest(
            path = path,
            requestId = requestId,
            cachedRequestId = cachedRequestId,
            resultSetId = resultSetId,
            rootDataFetchId = rootDataFetchId,
            serviceDataFetchId = serviceDataFetchId,
        )
    }

    override fun storeImpressionRequest(
        requestString: String,
        path: String,
        requestId: String,
        cachedRequestId: String?,
        resultSetId: String?,
        componentContainerData: List<ComponentContainerData>,
        rootDataFetchId: String?,
        serviceDataFetchId: String?,
    ): RecordedImpressionRequest? {
        storeImpressionRequestCalls.add(path to requestId)
        return RecordedImpressionRequest(
            path = path,
            requestId = requestId,
            cachedRequestId = cachedRequestId,
            resultSetId = resultSetId,
            rootDataFetchId = rootDataFetchId,
            serviceDataFetchId = serviceDataFetchId,
        )
    }

    override fun recordFilterImpression(impression: ImpressionRequestFilter) = Unit

    override fun recordPromoLabelImpression(requestId: String?, promoLabels: Map<String, String?>) = Unit

    override fun recordSuggestionImpressions(impressions: List<SuggestionImpression>) = Unit

    override fun recordLayoutImpression(impression: LayoutElementImpression) {
        layoutImpressionCalls.add(impression)
    }

    override fun recordEmailCarouselModelImpression(
        outgoingEmailToken: Token<OUTGOING_EMAIL>,
        emailTemplate: EmailTemplate,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>?,
        carouselModel: EmailCarousel.Model?,
    ) = Unit

    override fun recordBrandReviewImpressions(
        requestId: String,
        brandReviews: Collection<BrandReview>,
        surface: String,
        positionStart: Int,
    ) = Unit

    override fun recordProductReviewImpressions(
        requestId: String,
        productReviews: Collection<ProductReview>,
        surface: String,
        positionStart: Int,
    ) = Unit

    override fun generateImpressionId(forAdImpression: Boolean): String = "test-impression-id"
}
