package com.faire.layout.see_more.recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.SEE_MORE_STORES_LIKE_YOURS_TOP_REORDERED
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout.stores_like_yours.DynamoTopReorderedProductsFetcher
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

private const val TITLE_KEY = "layout.api.stores_like_yours_hub_top_reordered.title"

/**
 * The see-more grid behind the Stores Like Yours Hub's "Top reordered products" carousel.
 */
@Singleton
@TagProductArea(ProductArea.SEE_MORE_PAGE)
class SeeMoreStoresLikeYoursTopReorderedSduiProducerRecommender @Inject internal constructor(
    private val dataResolver: StoresLikeYoursSeeMoreDataResolver,
    private val topReorderedProductsFetcher: DynamoTopReorderedProductsFetcher,
) : ComponentProducerRecommender<SeeMoreSduiData>() {

    override val config = RecommenderConfig()

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val sessionData = dataResolver.treatedRetailer(context) ?: return@produced null
            val topReordered = topReorderedProductsFetcher.topReorderedProducts(
                sessionData.retailerToken,
                limit = dataResolver.candidateLimit(context),
            ) as? StoresLikeYoursModuleResult.Available ?: return@produced null

            dataResolver.resolve(
                recommenderClassName = getRecommenderClassName(),
                componentName = SEE_MORE_STORES_LIKE_YOURS_TOP_REORDERED,
                products = topReordered.data.products,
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
