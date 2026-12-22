package com.faire.layout_compiler

import com.faire.common.TokenType
import com.faire.common.tokenType
import com.faire.layout.LayoutElementTokenType
import com.faire.proto.data.LayoutElement

private val CATEGORY_TILE_TYPES = setOf(
    LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL,
    LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL,
)

fun LayoutElement.getRecommenderByContext(context: LayoutCompilerContext): ComponentRecommender<out RecommenderData, out RecommenderData>? {
    return context.recommenderByClassName[this.recommenderClassName]
}

fun LayoutElement.getTokenType(): LayoutElementTokenType? {
    val tokenType = this.tokens.firstOrNull()?.tokenType()
    return when {
        tokenType == TokenType.BRAND -> LayoutElementTokenType.BRAND
        tokenType == TokenType.PRODUCT -> LayoutElementTokenType.PRODUCT
        tokenType == TokenType.FLASH_SALE -> LayoutElementTokenType.FLASH_SALE
        this.type in CATEGORY_TILE_TYPES -> LayoutElementTokenType.CATEGORY
        tokenType == TokenType.RETAILER_BRAND_INSIGHT -> LayoutElementTokenType.RETAILER_BRAND_INSIGHT
        this.type == LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL -> LayoutElementTokenType.IMAGE_FAN
        else -> null
    }
}
