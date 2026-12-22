package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement

/**
 * Recommends layout elements for a given display page based on an identifier.
 */
abstract class IdentifierBasedLayoutRecommender :
    LayoutElementRecommender(),
    IdentifierBasedComponentRecommender<
        LayoutElementRecommenderDataInterface,
        LayoutElementRecommenderDataInterface,
        >

/**
 * Recommends layout elements for a given display page based on a retailer token.
 * This is a specialization of [IdentifierBasedLayoutRecommender] when we recommend elements for a retailer.
 */
abstract class RetailerLayoutRecommender : IdentifierBasedLayoutRecommender() {

    /** Return a list of partially constructed layout elements.
     * Set tokens and type and [com.faire.layout_compiler.LayoutCompiler] will populate the LayoutElementData during
     * compilation (usually at time of page fetch).
     * */
    abstract fun recommend(context: LayoutCalculatorContext, retailerToken: Token<RETAILER>): List<LayoutElement>

    final override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        val retailerToken = context.retailerToken ?: return listOf()
        return recommend(context, retailerToken)
    }
}
