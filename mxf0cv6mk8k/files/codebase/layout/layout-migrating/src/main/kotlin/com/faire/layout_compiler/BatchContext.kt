package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.InsightTile
import com.faire.proto.data.LayoutElementImageFanTile

interface BatchContext {
    fun isEmpty(): Boolean
    fun recoverProductTiles(products: List<ProductForEnrichment>): Map<ProductForEnrichment, EnrichedProductTile>
    fun recoverBrandTiles(keys: List<Token<BRAND>>): Map<Token<BRAND>, EnrichedBrandTile>
    fun recoverFlashSaleTiles(keys: List<Token<FLASH_SALE>>): Map<Token<FLASH_SALE>, FlashSaleTile>
    fun recoverInsightTiles(keys: List<Token<RETAILER_BRAND_INSIGHT>>): Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile>
    fun recoverCategoryTiles(keys: List<String>): Map<String, CategoryTile>
    fun recoverImageFanTiles(keys: List<String>): Map<String, LayoutElementImageFanTile>

    companion object {
        val EMPTY: BatchContext = EmptyBatchContext
    }
}

private object EmptyBatchContext : BatchContext {
    override fun isEmpty(): Boolean = true
    override fun recoverProductTiles(products: List<ProductForEnrichment>): Map<ProductForEnrichment, EnrichedProductTile> =
        mapOf()
    override fun recoverBrandTiles(keys: List<Token<BRAND>>): Map<Token<BRAND>, EnrichedBrandTile> = mapOf()
    override fun recoverFlashSaleTiles(keys: List<Token<FLASH_SALE>>): Map<Token<FLASH_SALE>, FlashSaleTile> = mapOf()

    override fun recoverInsightTiles(
        keys: List<Token<RETAILER_BRAND_INSIGHT>>,
    ): Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile> = mapOf()

    override fun recoverCategoryTiles(keys: List<String>): Map<String, CategoryTile> = mapOf()
    override fun recoverImageFanTiles(keys: List<String>): Map<String, LayoutElementImageFanTile> = mapOf()
}
