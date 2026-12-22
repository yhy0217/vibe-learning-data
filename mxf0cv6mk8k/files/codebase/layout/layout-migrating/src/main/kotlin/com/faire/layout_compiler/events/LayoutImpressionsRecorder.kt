package com.faire.layout_compiler.events

import com.faire.common.filterNotNullKeys
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.BrandImpression
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.events.ImpressionsRecorder.RecordedImpressionRequest
import com.faire.events.LayoutElementImpression
import com.faire.events.RecordableProductTile
import com.faire.events.TileImpressionMetadataCalculator
import com.faire.events.toBadgesForProductImpressions
import com.faire.events.toLeanProductTilesForImpressions
import com.faire.events.toRecordableProductTile
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.product_tiles.presentation.toRecordableProductTile
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.proto.badges.Badge
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BadgesForProductImpressions
import com.faire.proto.data.BrandHighlightTile
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.ImmersiveBrandTile
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.retailers.free_shipping.ImpressionSetting.LOG_IMPRESSION_RECORDING_SKIPS_ENABLED
import com.faire.settings.Settings
import com.google.gson.Gson
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class LayoutImpressionsRecorder @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val clock: Clock,
    private val impressionsRecorder: ImpressionsRecorder,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val gson: Gson,
) {

    fun recordImpression(
        displayPage: ComponentDisplayPage,
        components: List<Component>,
        categoryPageIdentifier: String?,
        request: Message<*, *>?,
        requestId: String,
        impressionPagination: ImpressionPagination? = null,
        basePath: String? = null,
        postSlottingCandidateSetIdByImpressionId: Map<String, String> = mapOf(),
        productImpressionBadgesByImpressionId: Map<String, ProductImpressionBadges> = mapOf(),
        cachedRequestId: String? = null,
        cachedRequestIdByImpressionId: Map<String, String> = mapOf(),
    ) {
        val impressionData = components.map {
            it.toImpressionRecordingData(categoryPageIdentifier, productImpressionBadgesByImpressionId)
        }
        val positionedImpressionData = when {
            impressionPagination == null -> impressionData
            displayPage == ComponentDisplayPage.HOMEPAGE ->
                withHomeFeedTilePositions(impressionData, impressionPagination)
            else -> withContainerTilePositions(impressionData)
        }
        record(
            impressionData = positionedImpressionData,
            request = request,
            requestId = requestId,
            path = basePath ?: LayoutImpressionPathResolver.getImpressionBasePathByDisplayPage(displayPage),
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
            cachedRequestId = cachedRequestId,
            cachedRequestIdByImpressionId = cachedRequestIdByImpressionId,
        )
    }

    /**
     * Temporary unified impression recording method for the migration period when a single layout
     * fetch may include both old-style [LayoutElement]-based recommenders and new-style [Component]
     * recommenders. Records exactly one impression request for the fetch, while logging layout
     * impressions and product/brand tile impressions individually per item, preserving the original
     * feed order so that logged positions reflect the actual position of each element or component.
     *
     * Should be removed once all recommenders have fully migrated from [LayoutElement] to [Component].
     */
    fun recordImpression(
        displayPage: LayoutElement.DisplayPage,
        items: List<LayoutElementOrSduiComponent>,
        categoryPageIdentifier: String?,
        request: Message<*, *>?,
        requestId: String,
    ) {
        val impressionData = items.mapNotNull { item ->
            item.layoutElement?.toImpressionRecordingData()
                ?: item.sduiComponent?.toImpressionRecordingData(
                    categoryPageIdentifier = categoryPageIdentifier,
                    productImpressionBadgesByImpressionId = mapOf(),
                )
        }
        record(
            impressionData = impressionData,
            request = request,
            requestId = requestId,
            path = LayoutImpressionPathResolver.getImpressionBasePathByDisplayPage(displayPage.toComponentDisplayPage()),
        )
    }

    fun recordTileImpression(
        displayPage: LayoutElement.DisplayPage,
        layoutElements: List<LayoutElement>,
        requestId: String,
    ) {
        val impressionData = layoutElements.map { it.toImpressionRecordingData() }
        record(
            impressionData = impressionData,
            // The request is unused when recordOnlyTileImpressions is true, so we don't pass anything along here
            request = null,
            requestId = requestId,
            path = LayoutImpressionPathResolver.getImpressionBasePathByDisplayPage(displayPage.toComponentDisplayPage()),
            recordOnlyTileImpressions = true,
        )
    }

    private fun record(
        impressionData: List<ImpressionRecordingData>,
        request: Message<*, *>?,
        requestId: String,
        path: String,
        recordOnlyTileImpressions: Boolean = false,
        postSlottingCandidateSetIdByImpressionId: Map<String, String> = mapOf(),
        cachedRequestId: String? = null,
        cachedRequestIdByImpressionId: Map<String, String> = mapOf(),
    ) {
        val userSessionData = sessionDataProvider.get()
        if (userSessionData == null) {
            if (settings.get(LOG_IMPRESSION_RECORDING_SKIPS_ENABLED)) {
                logger.warn(
                    "Skipping layout impression recording because session data is unavailable",
                    CustomLogDetails.metadata("requestId" to requestId),
                )
            }
            return
        }

        // Dark-read (shadow) traffic intentionally does not record impressions; not logged as a skip.
        if (actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true) return

        val retailerToken = userSessionData.retailerTokenString

        val resolvedImpressionData = withBrandHighlightProductPositions(impressionData)

        val componentContainerData = resolvedImpressionData.flatMap { impression ->
            listOfNotNull(
                impression.productContainerDefinition?.let { definition ->
                    ComponentContainerData.forProduct(
                        productSurfaceContainer = definition.productSurfaceContainer,
                        productContainerVariant = definition.productContainerVariant,
                    )
                },
                impression.brandContainerDefinition?.let { definition ->
                    ComponentContainerData.forBrand(
                        brandSurfaceContainer = definition.brandSurfaceContainer,
                        brandContainerVariant = definition.brandContainerVariant,
                    )
                },
            )
        }

        if (!recordOnlyTileImpressions) {
            impressionsRecorder.storeImpressionRequest(
                request = request,
                path = path,
                requestId = requestId,
                cachedRequestId = cachedRequestId,
                componentContainerData = componentContainerData,
            )
        }

        val createdAt = Instant.ofEpochMilli(clock.currentTimeMillis())

        var offset = -1
        for (data in resolvedImpressionData) {
            val pathWithOnClickName = "$path/${data.onClickEventName}"
            val layoutElementDataPath = data.impressionPath ?: pathWithOnClickName

            if (
                data.type == null ||
                data.onClickEventName == null ||
                data.elementName == null ||
                data.type == LayoutElement.Type.NO_OP_LAYOUT_ELEMENT.name
            ) {
                continue
            }

            offset += 1

            if (!recordOnlyTileImpressions) {
                impressionsRecorder.recordLayoutImpression(
                    LayoutElementImpression(
                        requestId = requestId,
                        retailerToken = retailerToken,
                        name = data.elementName,
                        type = data.type,
                        path = data.impressionPath ?: path,
                        position = offset + 1,
                        createdAt = createdAt,
                        categoryPageIdentifier = data.categoryPageIdentifier,
                        impressionId = data.impressionId,
                    ),
                )
            }

            // Our carousels are all homogenous right now, so each carousel is going to contain either tiles that record
            // brand impressions or tiles that record product impressions
            recordBrandImpressions(
                impressionRecordingData = data,
                requestId = requestId,
                path = layoutElementDataPath,
                userSessionData = userSessionData,
                retailerToken = retailerToken,
                createdAt = createdAt,
            )

            recordProductTileImpressions(
                impressionRecordingData = data,
                requestId = requestId,
                path = layoutElementDataPath,
                postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
                cachedRequestIdByImpressionId = cachedRequestIdByImpressionId,
            )
        }
    }

    /**
     * Home feed only: one product counter across the whole feed, offset by earlier pages, that carousels continue.
     * Brand tiles keep their per-component positions.
     */
    private fun withHomeFeedTilePositions(
        impressionData: List<ImpressionRecordingData>,
        impressionPagination: ImpressionPagination,
    ): List<ImpressionRecordingData> {
        var lastPosition = (impressionPagination.pageNumber - 1) * impressionPagination.pageSize
        return impressionData.map { data ->
            if (data.excludeProductTilesFromFeedPagination || data.hasImmersiveBrandTiles) {
                data
            } else {
                val overridePositions = data.recordableProductTiles.mapNotNull { tile ->
                    lastPosition += 1
                    tile.impressionId?.let { it to lastPosition }
                }.toMap()
                data.copy(
                    overridePositionsByImpressionId = data.overridePositionsByImpressionId + overridePositions,
                )
            }
        }
    }

    /**
     * Numbers product tiles and brand tiles separately within each container, continuing across the components a
     * container is split into. A repeated impression id in a container, such as a carousel sent once per viewport,
     * keeps the position it was first given.
     */
    private fun withContainerTilePositions(
        impressionData: List<ImpressionRecordingData>,
    ): List<ImpressionRecordingData> {
        val productPositions = ContainerTilePositions()
        val brandPositions = ContainerTilePositions()
        return impressionData.map { data ->
            if (data.excludeProductTilesFromFeedPagination || data.hasImmersiveBrandTiles) {
                data
            } else {
                val overridePositions = productPositions.assign(
                    containerKey = data.productContainerDefinition ?: data.onClickEventName,
                    impressionIds = data.recordableProductTiles.map { it.impressionId },
                ) + brandPositions.assign(
                    containerKey = data.brandContainerDefinition ?: data.onClickEventName,
                    impressionIds = data.brandTiles.map { it.impressionId },
                )
                data.copy(
                    overridePositionsByImpressionId = data.overridePositionsByImpressionId + overridePositions,
                )
            }
        }
    }

    private class ContainerTilePositions {
        private val lastPositionByContainer = mutableMapOf<Any?, Int>()
        private val positionByContainerAndImpressionId = mutableMapOf<Pair<Any?, String>, Int>()

        fun assign(containerKey: Any?, impressionIds: List<String?>): Map<String, Int> {
            return impressionIds.mapNotNull { impressionId ->
                if (impressionId == null) {
                    next(containerKey)
                    null
                } else {
                    impressionId to positionByContainerAndImpressionId.getOrPut(containerKey to impressionId) {
                        next(containerKey)
                    }
                }
            }.toMap()
        }

        private fun next(containerKey: Any?): Int {
            val position = lastPositionByContainer.getOrElse(containerKey) { 0 } + 1
            lastPositionByContainer[containerKey] = position
            return position
        }
    }

    private fun withBrandHighlightProductPositions(
        impressionData: List<ImpressionRecordingData>,
    ): List<ImpressionRecordingData> {
        val positionByPath = mutableMapOf<String, Int>()
        return impressionData.map { data ->
            val pathKey = data.impressionPath ?: data.onClickEventName
            if (!data.excludeProductTilesFromFeedPagination || pathKey == null) {
                data
            } else {
                val highlightPositions = data.recordableProductTiles.mapNotNull { tile ->
                    val impressionId = tile.impressionId ?: return@mapNotNull null
                    val nextPosition = positionByPath.getOrElse(pathKey) { 0 } + 1
                    positionByPath[pathKey] = nextPosition
                    impressionId to nextPosition
                }.toMap()
                data.copy(
                    overridePositionsByImpressionId = data.overridePositionsByImpressionId + highlightPositions,
                )
            }
        }
    }

    private fun recordBrandImpressions(
        impressionRecordingData: ImpressionRecordingData,
        requestId: String,
        path: String,
        userSessionData: SessionData,
        retailerToken: String?,
        createdAt: Instant,
    ) {
        val brandImpressions = impressionRecordingData.brandTiles.mapIndexedNotNull { index, brandTile ->
            // we dont record brand impressions for insight tiles because they're logged as product impressions
            val brandToken = brandTile.token ?: return@mapIndexedNotNull null

            val badgesJson = generateBadgesJsonForBrandImpression(brandTile.insiderBenefits, retailerToken)

            BrandImpression(
                requestId = requestId,
                visitId = userSessionData.visitId,
                dataFetchCandidateId = brandTile.impressionId,
                retailerToken = retailerToken,
                brandToken = brandToken,
                path = path,
                position = impressionRecordingData.overridePositionsByImpressionId[brandTile.impressionId]
                    ?: (index + 1),
                createdAt = createdAt,
                badgesJson = badgesJson,
                brandSurfaceContainer = impressionRecordingData.brandContainerDefinition?.brandSurfaceContainer,
                brandContainerVariant = impressionRecordingData.brandContainerDefinition?.brandContainerVariant,
            )
        }

        impressionsRecorder.filterAndRecordBrandImpressions(brandImpressions)
    }

    private fun recordProductTileImpressions(
        impressionRecordingData: ImpressionRecordingData,
        requestId: String,
        path: String,
        postSlottingCandidateSetIdByImpressionId: Map<String, String>,
        cachedRequestIdByImpressionId: Map<String, String>,
    ) {
        val cachedRequestId = impressionRecordingData.recordableProductTiles.firstNotNullOfOrNull { tile ->
            tile.impressionId?.let(cachedRequestIdByImpressionId::get)
        }
        impressionsRecorder.recordProductTileImpressions(
            tiles = impressionRecordingData.recordableProductTiles,
            recordedImpressionRequest = RecordedImpressionRequest(path, requestId, cachedRequestId),
            containerName = impressionRecordingData.onClickEventName.takeIf {
                impressionRecordingData.productContainerDefinition?.productSurfaceContainer ==
                    ProductSurfaceContainer.PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
            },
            overridePositionsByImpressionId = impressionRecordingData.overridePositionsByImpressionId,
            productSurfaceContainer = impressionRecordingData.productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = impressionRecordingData.productContainerDefinition?.productContainerVariant,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )
    }

    // if we have null values for insider free shipping, the results are computed by BrandImpressionInsiderBadgeFilter
    private fun generateBadgesJsonForBrandImpression(
        benefits: ApplicableMembershipBenefits?,
        retailerToken: String?,
    ): String {
        return if (benefits != null ||
            // in consolidation we don't need to re-fetch insider benefits as the enrichment is already done in this stage
            // and if a product tile doesn have insider badge in this stage, clients will not see it also
            retailerToken != null
        ) {
            gson.toJson(TileImpressionMetadataCalculator.getForBrand(benefits, existingImpressions = null))
        } else {
            "{}"
        }
    }

    /**
     * Extension function to convert a Component to ImpressionRecordingData.
     */
    private fun Component.toImpressionRecordingData(
        categoryPageIdentifier: String?,
        productImpressionBadgesByImpressionId: Map<String, ProductImpressionBadges>,
    ): ImpressionRecordingData {
        // If the component contains a layoutElement, use that for conversion
        val layoutElement = this.layoutElement
        if (layoutElement != null) {
            return layoutElement.toImpressionRecordingData()
        }

        // For other component types, extract tiles from specific component types
        val extractedTileData = extractTilesFromComponent(productImpressionBadgesByImpressionId)

        val elementName = this.loggingData?.componentName
        val loggingComponentContainer = this.loggingData?.componentContainerDefinition
            ?: ComponentContainerDefinitionConverter.getComponentContainerDefinition(elementName)

        return ImpressionRecordingData(
            type = this.loggingData?.componentType,
            onClickEventName = elementName,
            elementName = elementName,
            impressionPath = this.loggingData?.impressionPath,
            categoryPageIdentifier = categoryPageIdentifier,
            productContainerDefinition = loggingComponentContainer?.productContainerDefinition
                ?: extractedTileData.productContainerDefinition,
            brandContainerDefinition = loggingComponentContainer?.brandContainerDefinition,
            brandTiles = extractedTileData.brandTiles,
            recordableProductTiles = extractedTileData.recordableProductTiles,
            overridePositionsByImpressionId = mapOf(),
            excludeProductTilesFromFeedPagination = extractedTileData.excludeProductTilesFromFeedPagination,
            hasImmersiveBrandTiles = extractedTileData.hasImmersiveBrandTiles,
        )
    }

    /**
     * Extension function to extract tile data from a Component based on its type.
     */
    private fun Component.extractTilesFromComponent(
        productImpressionBadgesByImpressionId: Map<String, ProductImpressionBadges>,
    ): ExtractedTileData {
        return when {
            this.carouselComponent != null -> extractTilesData(
                tiles = this.carouselComponent!!.tiles,
                productImpressionBadgesByImpressionId = productImpressionBadgesByImpressionId,
            )
            this.gridComponent != null -> extractTilesData(
                tiles = this.gridComponent!!.tiles,
                productImpressionBadgesByImpressionId = productImpressionBadgesByImpressionId,
            )
            this.tileWrapperComponent != null -> extractTilesData(
                tiles = listOfNotNull(this.tileWrapperComponent!!.tile),
                productImpressionBadgesByImpressionId = productImpressionBadgesByImpressionId,
            )
            else -> ExtractedTileData(
                brandTiles = listOf(),
                recordableProductTiles = listOf(),
            )
        }
    }

    /**
     * Common logic to extract tile data from a list of Tiles
     */
    private fun extractTilesData(
        tiles: List<Tile>,
        productImpressionBadgesByImpressionId: Map<String, ProductImpressionBadges>,
    ): ExtractedTileData {
        val brandTiles = tiles.mapNotNull { it.brandTile?.brand }
        val recordableProductTiles = tiles.mapNotNull { tile ->
            tile.productTile?.let {
                it.product?.toRecordableProductTile(brandBadges = it.brandInfo.toBadgesForProductImpressions())
            }
                ?: tile.productWithBrandInfoTile?.let {
                    it.product?.toRecordableProductTile(brandBadges = it.brand.toBadgesForProductImpressions())
                }
                ?: tile.renderableProductTile?.toRecordableProductTileWithBadges(productImpressionBadgesByImpressionId)
        }
        val brandHighlightProductTiles = tiles.flatMap { tile ->
            tile.brandHighlightTile?.toRecordableProductTiles().orEmpty()
        }
        val immersiveBrandTiles = tiles.mapNotNull { it.immersiveBrandTile }
        val immersiveProductTiles = immersiveBrandTiles.flatMap { it.toRecordableProductTiles() }

        return ExtractedTileData(
            brandTiles = brandTiles + immersiveBrandTiles.mapNotNull { it.toBrandTileForImpression() },
            recordableProductTiles = recordableProductTiles + brandHighlightProductTiles + immersiveProductTiles,
            excludeProductTilesFromFeedPagination = brandHighlightProductTiles.isNotEmpty(),
            hasImmersiveBrandTiles = immersiveBrandTiles.isNotEmpty(),
            productContainerDefinition = immersiveBrandTiles.asSequence()
                .flatMap { it.productImages }
                .firstNotNullOfOrNull { it.productContainerDefinition },
        )
    }

    private fun RenderableProductTile.toRecordableProductTileWithBadges(
        productImpressionBadgesByImpressionId: Map<String, ProductImpressionBadges>,
    ): RecordableProductTile? {
        val productImpressionBadges = metadata?.loggingMetadata?.impressionId
            ?.let(productImpressionBadgesByImpressionId::get)
        return toRecordableProductTile(
            badges = productImpressionBadges?.badges.orEmpty(),
            brandBadges = productImpressionBadges?.brandBadges
                ?: TileImpressionMetadataCalculator.getForProduct(benefits = null),
        )
    }

    /**
     * Extension function to convert a LayoutElement to ImpressionRecordingData.
     */
    private fun LayoutElement.toImpressionRecordingData(categoryPageIdentifier: String? = null): ImpressionRecordingData {
        // Extract brand tiles
        val brandTiles = this.layoutElementData.mapNotNull { it.brandTile }

        // Extract product tiles and related data
        val leanProductTiles = this.layoutElementData.flatMap { layoutElementData ->
            layoutElementData.leanProductTile?.let { listOf(it) }
                ?: layoutElementData.leanProductWithBrandTile?.product?.let { listOf(it) }
                ?: layoutElementData.insightTile?.toLeanProductTilesForImpressions()
                ?: listOf()
        }

        val brandsByToken = this.layoutElementData
            .flatMap { layoutElementData ->
                layoutElementData.leanProductWithBrandTile?.brand?.let { listOf(it.token!! to it) }
                    ?: listOf()
            }
            .toMap()

        val overridePositions = this.layoutElementData.asSequence()
            .mapNotNull { it.insightTile }
            .mapIndexed { index, tile -> tile.products.associate { it.impressionId to index + 1 }.filterNotNullKeys() }
            .reduceOrNull { a, b -> a + b }
            ?: mapOf()

        val elementName = this.onClickEventName

        val loggingComponentContainer = this.loggingData?.componentContainerDefinition
            ?: ComponentContainerDefinitionConverter.getComponentContainerDefinition(elementName)

        return ImpressionRecordingData(
            type = this.type?.name,
            onClickEventName = elementName,
            elementName = elementName,
            impressionPath = this.impressionPathOverride,
            categoryPageIdentifier = categoryPageIdentifier ?: this.categoryPageIdentifier,
            impressionId = this.impressionId,
            productContainerDefinition = loggingComponentContainer?.productContainerDefinition,
            brandContainerDefinition = loggingComponentContainer?.brandContainerDefinition,
            brandTiles = brandTiles,
            recordableProductTiles = leanProductTiles.mapNotNull {
                it.toRecordableProductTile(
                    brandBadges = brandsByToken[it.product?.brandToken].toBadgesForProductImpressions(),
                )
            },
            overridePositionsByImpressionId = overridePositions,
        )
    }

    /**
     * Pagination of a filterable paginated section (FPS) batch compile. When set, tile positions follow the paginated
     * numbering: product and brand tiles are numbered separately within each container on every surface except the
     * home feed, whose product positions are absolute across the whole feed
     * (`(pageNumber - 1) * pageSize + indexInBatch + 1`).
     *
     * Applying the home feed page offset here means its request must not also carry pagination: the warehouse derives
     * a product impression's absolute position as `position + (pageNumber - 1) * pageSize`, reading the page fields
     * off the serialized request on the impression request row, so a request that repeats them applies the offset
     * twice and scatters later pages past the end of the stitched feed.
     */
    data class ImpressionPagination(
        val pageNumber: Int,
        val pageSize: Int,
    )

    /**
     * Data structure to hold extracted tile information from SDUI components
     */
    private data class ExtractedTileData(
        val brandTiles: List<BrandTile>,
        val recordableProductTiles: List<RecordableProductTile>,
        val excludeProductTilesFromFeedPagination: Boolean = false,
        val hasImmersiveBrandTiles: Boolean = false,
        val productContainerDefinition: ProductContainerDefinition? = null,
    )

    /**
     * Data structure containing the information needed to record impressions for a layout element.
     * This replaces passing the full LayoutElement to make the interface cleaner and more focused.
     */
    data class ImpressionRecordingData(
        // Layout element metadata
        val type: String?,
        val onClickEventName: String?,
        val elementName: String?, // elementName should be the same as onClickEventName, kept for logging name as it is
        val impressionId: String? = null,
        val impressionPath: String? = null,
        val categoryPageIdentifier: String? = null,

        // Logging data
        val productContainerDefinition: ProductContainerDefinition?,
        val brandContainerDefinition: BrandContainerDefinition?,

        // Tile data for impressions
        val brandTiles: List<BrandTile> = listOf(),
        val recordableProductTiles: List<RecordableProductTile> = listOf(),
        val overridePositionsByImpressionId: Map<String, Int> = mapOf(),
        val excludeProductTilesFromFeedPagination: Boolean = false,
        val hasImmersiveBrandTiles: Boolean = false,
    )
}

private data class BrandProductThumbnail(
    val productToken: String?,
    val impressionId: String?,
    val imageToken: String?,
)

private fun BrandHighlightTile.toRecordableProductTiles(): List<RecordableProductTile> {
    return toRecordableProductTiles(
        brandToken = brandInfo?.brandToken,
        insiderBenefits = brandInfo?.insiderBenefits,
        badges = brandInfo?.badges.orEmpty(),
        thumbnails = productImages.map { productImage ->
            BrandProductThumbnail(
                productToken = productImage.productToken,
                impressionId = productImage.impressionId,
                imageToken = productImage.productImage?.token,
            )
        },
    )
}

private fun ImmersiveBrandTile.toBrandTileForImpression(): BrandTile? {
    val brandInfo = brandInfo ?: return null
    return BrandTile(
        token = brandInfo.brandToken,
        insiderBenefits = brandInfo.insiderBenefits,
        impressionId = brandInfo.impressionId,
    )
}

private fun ImmersiveBrandTile.toRecordableProductTiles(): List<RecordableProductTile> {
    return toRecordableProductTiles(
        brandToken = brandInfo?.brandToken,
        insiderBenefits = brandInfo?.insiderBenefits,
        badges = brandInfo?.badges.orEmpty(),
        thumbnails = productImages.map { productImage ->
            BrandProductThumbnail(
                productToken = productImage.productToken,
                impressionId = productImage.impressionId,
                imageToken = productImage.image?.token,
            )
        },
    )
}

private fun toRecordableProductTiles(
    brandToken: String?,
    insiderBenefits: ApplicableMembershipBenefits?,
    badges: List<Badge>,
    thumbnails: List<BrandProductThumbnail>,
): List<RecordableProductTile> {
    val brandBadges = toBadgesForProductImpressions(
        brandToken = brandToken,
        insiderBenefits = insiderBenefits,
        badges = badges,
    )
    return thumbnails.mapNotNull { thumbnail ->
        val productToken = thumbnail.productToken ?: return@mapNotNull null
        val impressionId = thumbnail.impressionId ?: return@mapNotNull null
        RecordableProductTile(
            productToken = productToken,
            brandToken = brandToken,
            impressionId = impressionId,
            promotedBy = listOf(),
            imageToken = thumbnail.imageToken,
            badges = listOf(),
            imageOrientation = null,
            brandBadges = brandBadges,
        )
    }
}

private fun toBadgesForProductImpressions(
    brandToken: String?,
    insiderBenefits: ApplicableMembershipBenefits?,
    badges: List<Badge>,
): BadgesForProductImpressions {
    return LeanProductTile.Brand(
        token = brandToken,
        insiderBenefits = insiderBenefits,
        insiderLabel = badges.renderedInsiderLabel(),
    ).toBadgesForProductImpressions().copy(badges = badges)
}

private fun List<Badge>.renderedInsiderLabel(): InsiderLabel? {
    val text = firstOrNull { it.type == Badge.BadgeType.FREE_SHIPPING }
        ?.let { it.style?.responsiveBadgeMessage?.mobileAndAbove ?: it.style?.altText }
        ?.takeIf { it.isNotBlank() }
    return text?.let { InsiderLabel(text = it) }
}
