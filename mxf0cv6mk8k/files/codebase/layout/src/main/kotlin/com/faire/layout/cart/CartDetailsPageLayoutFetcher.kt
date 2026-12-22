package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartDetailsPageLayoutRequest
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
class CartDetailsPageLayoutFetcher @Inject internal constructor(
    private val cartDetailsLayoutCompiler: CartDetailsLayoutCompiler,
) {
    fun getPage(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): ViewLayout {
        val request = CartDetailsPageLayoutRequest(brandToken = brandToken.id)
        return cartDetailsLayoutCompiler.getSDUIPage(
            identifier = CartDetailsLayoutCompiler.buildIdentifier(retailerToken, brandToken),
            request = request,
        )
    }
}
