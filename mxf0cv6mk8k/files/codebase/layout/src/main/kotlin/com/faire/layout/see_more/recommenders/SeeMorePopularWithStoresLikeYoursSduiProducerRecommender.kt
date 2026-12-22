package com.faire.layout.see_more.recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService
import com.faire.layout.see_more.SeeMoreProductGridBuilder
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Emits the see-more "popular with stores like yours" grid for retailers in the predicted-GNN treatment,
 * re-running the carousel flow.
 */
@Singleton
@TagProductArea(ProductArea.SEE_MORE_PAGE)
class SeeMorePopularWithStoresLikeYoursSduiProducerRecommender @Inject internal constructor(
    private val seeMoreProductGridBuilder: SeeMoreProductGridBuilder,
    private val popularWithStoreLikeYourRecommendationService: PopularWithStoreLikeYourRecommendationService,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<SeeMoreSduiData>() {

    override val config = RecommenderConfig(
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerToken = context.retailerTokenOptional ?: return@produced null

            val tokens = popularWithStoreLikeYourRecommendationService
                .resolveSeeMoreProductRecommendations(retailerToken) ?: return@produced null

            if (!seeMoreLayoutRecommenderUtils.hasEnoughForSeeMorePage(tokens.size)) return@produced null

            SeeMoreSduiData(
                recommenderClassName = getRecommenderClassName(),
                onClickEventName = SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS,
                recoveryKeys = tokens
                    .take(seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(context.displayPage))
                    .map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: SeeMoreSduiData,
        batch: TileBatch,
    ): List<Component> {
        return seeMoreProductGridBuilder.build(
            context = context,
            data = data,
            batch = batch,
            webTitle = { stringTranslator.get("layout.api.popular_with_stores_like_yours_carousel.title") },
        )
    }
}
