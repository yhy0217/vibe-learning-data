package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.seo.C4AndC5TopImagesDynamoProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_PRODUCT_COLLAGE_IMAGES = 20

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutC4HeroProductCollageImagesResolver @Inject constructor(
    private val c4AndC5TopImagesDynamoProvider: C4AndC5TopImagesDynamoProvider,
    private val imageQueriesProvider: ImageQueriesProvider,
    private val transactor: Transactor,
) {
    fun resolve(c4PathIdentifier: String): List<Image> {
        val imageTokens = c4AndC5TopImagesDynamoProvider.get(listOf(c4PathIdentifier))[c4PathIdentifier]
            ?: return listOf()
        val distinctTokenIds = imageTokens.map { it.id }.distinct()
        if (distinctTokenIds.isEmpty()) {
            return listOf()
        }
        val imageByTokenId = transactor.callReplicaReadOnly { session ->
            imageQueriesProvider.findByTokens(session, distinctTokenIds)
                .mapNotNull { image -> image.token?.let { token -> token to image } }
                .toMap()
        }
        return distinctTokenIds.mapNotNull { tokenId ->
            val image = imageByTokenId[tokenId] ?: return@mapNotNull null
            val url = image.url ?: return@mapNotNull null
            Image(
                url = url,
                altText = image.altText,
            )
        }.take(MAX_PRODUCT_COLLAGE_IMAGES)
    }
}
