@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.SeeMoreRecommenderType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TOP_REORDERED_TITLE_KEY = "layout.api.stores_like_yours_hub_top_reordered.title"
private const val TOP_REORDERED_SUBTITLE_KEY = "layout.api.stores_like_yours_hub_top_reordered.subtitle"

@Singleton
internal class StoresLikeYoursHubTopReorderedProductsProducerRecommender @Inject constructor(
    private val carouselBuilder: StoresLikeYoursHubProductCarouselBuilder,
) : ComponentProducerRecommender<StoresLikeYoursHubProductCarouselData>() {
    override val config = StoresLikeYoursHubProductCarouselBuilder.CONFIG

    @Produces
    fun produces(context: LayoutCompilerContext, products: StoresLikeYoursHubProducts?): RecommenderData? {
        return produced(context) {
            StoresLikeYoursHubProductCarouselDataResolver.resolve(
                products?.topReordered,
                OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: StoresLikeYoursHubProductCarouselData,
        batch: TileBatch,
    ): List<Component> {
        return carouselBuilder.build(
            context = context,
            data = data,
            batch = batch,
            titleKey = TOP_REORDERED_TITLE_KEY,
            subtitleKey = TOP_REORDERED_SUBTITLE_KEY,
            seeMoreRecommenderType = SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED,
        )
    }
}
