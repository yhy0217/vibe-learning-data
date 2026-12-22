package com.faire.trends.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.trends.TrendsComponentsInput
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val TRENDS_PATH = "/trends"

@Singleton
internal class TrendsLeanProductTilesProducer @Inject constructor(
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val impressionsRecorder: ImpressionsRecorder,
) : Producer {
    @Produces
    fun produces(
        input: TrendsComponentsInput,
        productTokens: List<Token<TokenType.PRODUCT>>,
        @RequestId requestId: String,
    ): LeanProductTilesWithBrands {
        if (productTokens.isEmpty()) {
            return LeanProductTilesWithBrands(
                products = mapOf(),
                brands = mapOf(),
            )
        }

        val products = productTokens.map { token ->
            ProductForEnrichment(
                token = token,
                promotedBy = listOf(),
                isPromoted = false,
                impressionId = impressionsRecorder.generateImpressionId(),
            )
        }

        val leanProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products,
            renderingConfig = LegacyRenderingConfig.DISCOVER_BESTSELLERS_FOCUS,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )

        val componentContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.TREND_DETAILS_PAGE_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = "$TRENDS_PATH/${input.trendToken.id}",
            requestId = requestId,
            cachedRequestId = null,
            rootDataFetchId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = componentContainerDefinition.productSurfaceContainer,
                    productContainerVariant = componentContainerDefinition.productContainerVariant,
                ),
            ),
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = null,
            tiles = leanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER_BESTSELLERS_FOCUS].orEmpty(),
            brandsByToken = leanProductTilesWithBrands.brands,
            productSurfaceContainer = componentContainerDefinition.productSurfaceContainer,
            productContainerVariant = componentContainerDefinition.productContainerVariant,
        )

        return leanProductTilesWithBrands
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class TrendsLeanProductTilesProducerQualifier
}
