package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.events.ImpressionsRecorder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BrandTile
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Produces brand tiles with impression IDs populated.
 */
@RunOnRequestThread
@Singleton
class BrandTileImpressionIdProducer @Inject internal constructor(
    private val impressionsRecorder: ImpressionsRecorder,
) : Producer {
    @Produces
    fun produces(
        @BrandTilesWithoutImpressionIds brandTiles: Map<Token<BRAND>, BrandTile>,
    ): Map<Token<BRAND>, BrandTile> {
        return brandTiles.mapValues { (_, brandTile) ->
            brandTile.copy(
                // Populate impression ID if it isn't already populated.
                impressionId = brandTile.impressionId ?: impressionsRecorder.generateImpressionId(forAdImpression = false),
            )
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class BrandTilesWithoutImpressionIds
}
