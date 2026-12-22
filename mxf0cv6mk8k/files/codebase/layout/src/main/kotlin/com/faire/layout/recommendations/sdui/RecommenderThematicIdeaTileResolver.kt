package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactory
import com.faire.layout.ProductForEnrichment
import com.faire.layout.getThematicIdeaPageUrl
import com.faire.layout.product_tiles.presentation.toProto
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIMultiImageTileFactory
import com.faire.layout_compiler.BatchContext
import com.faire.proto.data.Action
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Tile
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves thematic ideas into SDUI tiles: recovers each idea's first
 * [ThematicIdeaConstants.IMAGE_CANDIDATES_PER_TILE] [ThematicIdeaData.productTokens] out of [BatchContext],
 * keeps the first [ThematicIdeaConstants.IMAGES_PER_TILE] that resolve to an image, and builds one
 * [SDUIMultiImageTileFactory] tile per idea (its name, description, images, and a link to the idea's
 * detail page). Ideas with no resolvable product images are dropped; tile position numbering only
 * advances for ideas that actually produce a tile, so it never skips a number.
 */
@Singleton
internal class RecommenderThematicIdeaTileResolver @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
) {
    fun resolveThematicIdeaTiles(
        ideas: List<ThematicIdeaData>,
        productKeys: List<ProductForEnrichment>,
        batch: BatchContext,
    ): List<Tile> {
        if (ideas.isEmpty()) return listOf()

        val productKeyByToken = productKeys.associateBy { it.token }
        val imageKeysByIdea = ideas.associateWith { idea ->
            idea.productTokens
                .take(ThematicIdeaConstants.IMAGE_CANDIDATES_PER_TILE)
                .mapNotNull { productKeyByToken[it] }
        }
        val enrichedByKey = batch.recoverProductTiles(imageKeysByIdea.values.flatten().distinct())
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val ideaImages = ideas.mapNotNull { idea ->
            val images = imageKeysByIdea.getValue(idea)
                .mapNotNull { enrichedByKey[it]?.productTile?.bestImage?.toProto() }
                .take(ThematicIdeaConstants.IMAGES_PER_TILE)
            if (images.isEmpty()) null else idea to images
        }

        return ideaImages.mapIndexedNotNull { index, (idea, images) ->
            SDUIMultiImageTileFactory.buildTile(
                instanceIdentifier = idea.token.id,
                tilePosition = index,
                title = idea.name,
                subtitle = idea.description,
                images = images,
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = navigationResolver.resolveLink(urlFactory.getThematicIdeaPageUrl(idea.token)),
                        ),
                    ),
                ),
            )
        }
    }
}
