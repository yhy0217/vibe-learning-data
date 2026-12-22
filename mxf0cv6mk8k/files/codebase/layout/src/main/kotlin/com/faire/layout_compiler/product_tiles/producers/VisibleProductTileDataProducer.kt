package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.session.SessionData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class VisibleProductTileData(
    val byRenderingConfig: Map<LegacyRenderingConfig, List<ProductTileData>>,
)

@Singleton
@RunOnRequestThread
class VisibleProductTileDataProducer @Inject internal constructor(
    private val debugBadgesVisibilityResolver: DebugBadgesVisibilityResolver,
) : Producer {
    @Produces
    fun produces(
        productTileDataByRenderingConfig: Map<LegacyRenderingConfig, List<ProductTileData>>,
        sessionData: SessionData,
    ): VisibleProductTileData {
        if (debugBadgesVisibilityResolver.shouldShowDebugBadges(sessionData)) {
            return VisibleProductTileData(productTileDataByRenderingConfig)
        }

        return VisibleProductTileData(
            productTileDataByRenderingConfig.mapValues { (_, tiles) ->
                tiles.map { tile ->
                    tile.copy(
                        badgeList = tile.badgeList?.let { badgeList ->
                            badgeList.copy(
                                badges = badgeList.badges.filter { it.displayToUser == true },
                            )
                        },
                    )
                }
            },
        )
    }
}
