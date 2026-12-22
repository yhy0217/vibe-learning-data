package com.faire.layout_compiler.layout_enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.DbBrand.Companion.getBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbFlashSale.Companion.getFlashSalesByTokens
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.proto.data.FlashSale
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealLayoutEntitiesProvider @Inject constructor(
    private val wireCache: WireCache,
) : LayoutEntitiesProvider {
    override fun getLayoutBrandsByToken(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, LayoutBrand> {
        return wireCache.getBrandsByTokens(brandTokens)
    }

    override fun getLayoutBrand(brandToken: Token<BRAND>): LayoutBrand {
        return wireCache.getBrand(brandToken)
    }

    override fun getLayoutProductsByToken(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, LayoutProduct> {
        return wireCache.getProductsByTokens(productTokens)
    }

    override fun getLayoutProduct(productToken: Token<PRODUCT>): LayoutProduct {
        return wireCache.getProduct(productToken)
    }

    override fun getFlashSalesByToken(
        flashSaleTokens: Collection<Token<FLASH_SALE>>,
    ): Map<Token<FLASH_SALE>, FlashSale> {
        return wireCache.getFlashSalesByTokens(flashSaleTokens)
    }

    override fun getLayoutRetailer(retailerToken: Token<RETAILER>): LayoutRetailer? {
        return wireCache.getRetailer(retailerToken)
    }
}
