package com.faire.layout.brand_page.producers

import com.faire.layout.ProductTileServiceResults
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LeanProductTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RenderedGridTilesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        tileComponents: List<Component>,
        productTileResults: ProductTileServiceResults,
    ): RenderedGridTiles {
        val renderedProductTokens = tileComponents.mapNotNull {
            it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier
        }
        val renderedProductTokenIds = renderedProductTokens.toSet()
        val renderedTiles = productTileResults.productTiles.filter { tile ->
            tile.product?.token in renderedProductTokenIds
        }
        return RenderedGridTiles(renderedTiles = renderedTiles, renderedProductTokens = renderedProductTokens)
    }

    data class RenderedGridTiles(
        val renderedTiles: List<LeanProductTile>,
        val renderedProductTokens: List<String>,
    )
}
