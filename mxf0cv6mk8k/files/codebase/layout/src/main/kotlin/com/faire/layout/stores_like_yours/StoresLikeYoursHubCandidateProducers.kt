@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val LIMIT = StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS

internal data class StoresLikeYoursHubTopReorderedCandidates(val candidates: StoresLikeYoursHubProductList)

internal data class StoresLikeYoursHubPopularNearYouCandidates(val candidates: StoresLikeYoursHubProductList)

internal data class StoresLikeYoursHubMatchesCandidates(val candidates: StoresLikeYoursHubProductList)

/**
 * Each Hub product carousel reads its own candidates in a producer of its own, so that the reads run in parallel and a
 * source failing only takes its own carousel away.
 */
@Singleton
internal class StoresLikeYoursHubTopReorderedCandidatesProducer @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val topReorderedProductsFetcher: DynamoTopReorderedProductsFetcher,
    private val storeTypeLabelResolver: StoresLikeYoursStoreTypeLabelResolver,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): StoresLikeYoursHubTopReorderedCandidates? {
        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = javaClass.name,
            step = RecommenderStep.PRODUCE,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        ) {
            val retailerToken = storesLikeYoursModuleData.treatedRetailer(context)?.retailerToken
                ?: return@runOrNull null
            val topReordered = topReorderedProductsFetcher.topReorderedProducts(retailerToken, LIMIT).availableOrNull()
                ?: return@runOrNull null
            StoresLikeYoursHubTopReorderedCandidates(
                StoresLikeYoursHubProductList(
                    products = topReordered.products,
                    storeType = storeTypeLabelResolver.resolve(topReordered.googleStoreType, context.localeKey),
                ),
            )
        }
    }
}

@Singleton
internal class StoresLikeYoursHubPopularNearYouCandidatesProducer @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val popularNearYouFetcher: DynamoPopularNearYouFetcher,
    private val storeTypeLabelResolver: StoresLikeYoursStoreTypeLabelResolver,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext, retailer: LayoutRetailer?): StoresLikeYoursHubPopularNearYouCandidates? {
        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = javaClass.name,
            step = RecommenderStep.PRODUCE,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        ) {
            storesLikeYoursModuleData.treatedRetailer(context) ?: return@runOrNull null
            val popularNearYou = retailer?.let { popularNearYouFetcher.popularNearYou(it, LIMIT) }.availableOrNull()
                ?: return@runOrNull null
            StoresLikeYoursHubPopularNearYouCandidates(
                StoresLikeYoursHubProductList(
                    products = popularNearYou.products,
                    storeType = storeTypeLabelResolver.resolve(popularNearYou.googleStoreType, context.localeKey),
                ),
            )
        }
    }
}

@Singleton
internal class StoresLikeYoursHubMatchesCandidatesProducer @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val matchedProductsFetcher: StoresLikeYoursProductsFetcher,
    private val signalsFetcher: StoresLikeYoursSignalsFetcher,
) : Producer {
    @Produces
    fun produces(context: LayoutCompilerContext): StoresLikeYoursHubMatchesCandidates? {
        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = javaClass.name,
            step = RecommenderStep.PRODUCE,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        ) {
            val retailerToken = storesLikeYoursModuleData.treatedRetailer(context)?.retailerToken
                ?: return@runOrNull null
            val matched = matchedProductsFetcher.products(retailerToken, LIMIT).availableOrNull()
                ?: return@runOrNull null
            StoresLikeYoursHubMatchesCandidates(
                StoresLikeYoursHubProductList(
                    products = matched,
                    storeType = signalsFetcher.signals(retailerToken).availableOrNull()?.storeType,
                ),
            )
        }
    }
}
