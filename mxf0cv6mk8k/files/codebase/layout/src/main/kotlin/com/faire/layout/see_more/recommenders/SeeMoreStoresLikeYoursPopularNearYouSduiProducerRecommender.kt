package com.faire.layout.see_more.recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.SEE_MORE_STORES_LIKE_YOURS_POPULAR_NEAR_YOU
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout.stores_like_yours.DynamoPopularNearYouFetcher
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleResult
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TITLE_KEY = "layout.api.stores_like_yours_hub_popular_near_you.title"

/**
 * The see-more grid behind the Stores Like Yours Hub's "Popular near you" carousel.
 */
@Singleton
@TagProductArea(ProductArea.SEE_MORE_PAGE)
class SeeMoreStoresLikeYoursPopularNearYouSduiProducerRecommender @Inject internal constructor(
    private val dataResolver: StoresLikeYoursSeeMoreDataResolver,
    private val popularNearYouFetcher: DynamoPopularNearYouFetcher,
) : ComponentProducerRecommender<SeeMoreSduiData>() {

    override val config = RecommenderConfig()

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val sessionData = dataResolver.treatedRetailer(context) ?: return@produced null
            val popularNearYou = popularNearYouFetcher.popularNearYou(
                context.retailer ?: return@produced null,
                limit = dataResolver.candidateLimit(context),
            ) as? StoresLikeYoursModuleResult.Available ?: return@produced null

            dataResolver.resolve(
                recommenderClassName = getRecommenderClassName(),
                componentName = SEE_MORE_STORES_LIKE_YOURS_POPULAR_NEAR_YOU,
                products = popularNearYou.data.products,
                retailerToken = sessionData.retailerToken,
                context = context,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: SeeMoreSduiData,
        batch: TileBatch,
    ): List<Component> {
        return dataResolver.build(context = context, data = data, batch = batch, titleKey = TITLE_KEY)
    }
}
