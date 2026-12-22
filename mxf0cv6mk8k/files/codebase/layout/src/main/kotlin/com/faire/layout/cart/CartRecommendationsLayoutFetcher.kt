package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.pages.cart.CartPageLayoutCompiler
import com.faire.proto.data.CartPageLayoutRequest
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
class CartRecommendationsLayoutFetcher @Inject internal constructor(
    private val settings: Settings,
    private val cartPageLayoutCompiler: CartPageLayoutCompiler,
) {
    fun getPage(retailerToken: Token<RETAILER>): ViewLayout {
        val defaultContainerTileLimit = settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        return cartPageLayoutCompiler.getSDUIPage(
            request = CartPageLayoutRequest(),
            identifier = retailerToken.id,
            defaultContainerTileLimit = defaultContainerTileLimit,
        )
    }
}
