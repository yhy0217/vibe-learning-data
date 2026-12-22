@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** The Hub's product carousels, in the order of the page: a product several offer is shown in the first of them. */
internal enum class StoresLikeYoursHubCarousel {
    TOP_REORDERED,
    POPULAR_NEAR_YOU,
    MATCHES,
}

internal data class StoresLikeYoursHubProductList(
    val products: List<Token<PRODUCT>>,
    val storeType: String?,
)

/** The products each Hub product carousel may show, or null for a carousel with nothing left to show. */
internal data class StoresLikeYoursHubProducts(
    val topReordered: StoresLikeYoursHubProductList?,
    val popularNearYou: StoresLikeYoursHubProductList?,
    val matches: StoresLikeYoursHubProductList?,
)

/**
 * Shares out the candidate products of the Hub's product carousels, so that a product the retailer already ordered is
 * shown nowhere and a product that several carousels offer is shown only in the first of them.
 */
@Singleton
internal class StoresLikeYoursHubProductsProducer @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val productSelector: StoresLikeYoursProductSelector,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        topReordered: StoresLikeYoursHubTopReorderedCandidates?,
        popularNearYou: StoresLikeYoursHubPopularNearYouCandidates?,
        matches: StoresLikeYoursHubMatchesCandidates?,
    ): StoresLikeYoursHubProducts? {
        val candidates = StoresLikeYoursHubCarousel.entries.associateWith { carousel ->
            when (carousel) {
                StoresLikeYoursHubCarousel.TOP_REORDERED -> topReordered?.candidates
                StoresLikeYoursHubCarousel.POPULAR_NEAR_YOU -> popularNearYou?.candidates
                StoresLikeYoursHubCarousel.MATCHES -> matches?.candidates
            }
        }
        if (candidates.values.all { it == null }) return null
        val retailerToken = storesLikeYoursModuleData.treatedRetailer(context)?.retailerToken ?: return null

        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = javaClass.name,
            step = RecommenderStep.PRODUCE,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        ) {
            val selected = productSelector.select(
                retailerToken = retailerToken,
                candidatesInPriorityOrder = candidates.mapValues { it.value?.products.orEmpty() },
            )
            fun carousel(carousel: StoresLikeYoursHubCarousel): StoresLikeYoursHubProductList? {
                val products = selected.getValue(carousel)
                if (products.isEmpty()) return null
                return StoresLikeYoursHubProductList(products = products, storeType = candidates[carousel]?.storeType)
            }
            StoresLikeYoursHubProducts(
                topReordered = carousel(StoresLikeYoursHubCarousel.TOP_REORDERED),
                popularNearYou = carousel(StoresLikeYoursHubCarousel.POPULAR_NEAR_YOU),
                matches = carousel(StoresLikeYoursHubCarousel.MATCHES),
            )
        }
    }
}
