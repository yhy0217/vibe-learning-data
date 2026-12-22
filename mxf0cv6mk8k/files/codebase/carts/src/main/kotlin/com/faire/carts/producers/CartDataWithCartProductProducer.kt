package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartDataWithCartProductProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @RequestedShipDates requestedShipDates: Map<String, Long>,
        cartItems: List<CartItem>,
        brandCarts: List<BrandCart>,
        brands: Map<Token<BRAND>, CartBrand>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        productDataPartition: ProductDataPartition,
    ): CartDataWithCartProduct {
        return CartDataWithCartProduct(
            requestedShipDates = requestedShipDates,
            cartItems = cartItems,
            brandCarts = brandCarts,
            brands = brands,
            products = products,
            productOptions = productOptions,
            itemsMissingProductData = productDataPartition.itemsMissingProductData.map { it.cartItem!! },
        )
    }
}
