package com.faire.layout.see_more.recommenders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.see_more.SeeMoreProductGridBuilder
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout.stores_like_yours.StoresLikeYoursHubProductCarouselBuilder
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleData
import com.faire.layout.stores_like_yours.StoresLikeYoursProductSelector
import com.faire.layout.stores_like_yours.treatedRetailer
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared by the see-more pages behind the Stores Like Yours Hub's "Shop all" buttons: they only show to retailers in a
 * treatment arm, are not found when too few products remain, and render the products as a titled grid. Sources that
 * read a whole list at once offer [candidateLimit] products, so the page can still fill up once ineligible ones are
 * filtered out. Products the retailer already ordered are left out, as in the Hub's carousels.
 */
@Singleton
@TagProductArea(ProductArea.SEE_MORE_PAGE)
internal class StoresLikeYoursSeeMoreDataResolver @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
    private val seeMoreProductGridBuilder: SeeMoreProductGridBuilder,
    private val stringTranslator: StringTranslator,
    private val productSelector: StoresLikeYoursProductSelector,
) {
    fun treatedRetailer(context: LayoutCompilerContext): RetailerSessionData? {
        return storesLikeYoursModuleData.treatedRetailer(context)
    }

    private fun productLimit(context: LayoutCompilerContext): Int {
        return seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(context.displayPage)
    }

    fun candidateLimit(context: LayoutCompilerContext): Int {
        return productLimit(context) * StoresLikeYoursHubProductCarouselBuilder.CANDIDATE_MULTIPLIER
    }

    fun resolve(
        recommenderClassName: String,
        componentName: String,
        products: List<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>,
        context: LayoutCompilerContext,
    ): SeeMoreSduiData? {
        val notOrdered = productSelector.selectNotOrdered(retailerToken, products)
        if (!seeMoreLayoutRecommenderUtils.hasEnoughForSeeMorePage(notOrdered.size)) return null
        return SeeMoreSduiData(
            recommenderClassName = recommenderClassName,
            onClickEventName = componentName,
            recoveryKeys = notOrdered.take(candidateLimit(context)).map { ProductForEnrichment(token = it) },
        )
    }

    fun build(
        context: LayoutCompilerContext,
        data: SeeMoreSduiData,
        batch: TileBatch,
        titleKey: String,
    ): List<Component> {
        return seeMoreProductGridBuilder.build(
            context = context,
            data = data,
            batch = batch,
            webTitle = { stringTranslator.get(titleKey) },
        )
    }
}
