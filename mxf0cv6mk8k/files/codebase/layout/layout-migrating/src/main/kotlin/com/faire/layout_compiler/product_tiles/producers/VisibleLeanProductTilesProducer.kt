package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class VisibleLeanProductTiles(
    val byScope: Map<LegacyRenderingConfig, List<LeanProductTile>>,
)

@Singleton
@RunOnRequestThread
class VisibleLeanProductTilesProducer @Inject internal constructor(
    private val debugBadgesVisibilityResolver: DebugBadgesVisibilityResolver,
) : Producer {
    @Produces
    fun produces(
        leanProductTilesByScope: Map<LegacyRenderingConfig, List<LeanProductTile>>,
        sessionData: SessionData,
    ): VisibleLeanProductTiles {
        if (debugBadgesVisibilityResolver.shouldShowDebugBadges(sessionData)) {
            return VisibleLeanProductTiles(leanProductTilesByScope)
        }

        return VisibleLeanProductTiles(
            leanProductTilesByScope.mapValues { (_, tiles) ->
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
