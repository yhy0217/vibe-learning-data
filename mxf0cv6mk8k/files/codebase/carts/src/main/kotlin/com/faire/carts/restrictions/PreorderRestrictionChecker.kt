package com.faire.carts.restrictions

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption
import com.faire.service.LocalizedMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

private const val PREORDERABLE_PRODUCT_CANNOT_BE_ADDED_MESSAGE =
    "cart.errors.preorderable_product_cannot_be_added"

@Singleton
internal class PreorderRestrictionChecker @Inject constructor(
    private val dataLoader: DataLoader,
) {

    fun verifyRestrictions(
        cartRetailer: CartRetailer?,
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOption: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
    ) {
        val brandTokens = cartItems.map { cartItem ->
            productOptionTokenToProductOption.getValue(cartItem.productOptionToken).brandToken
        }

        val canViewPreordersByBrand = dataLoader.loadCanViewPreorders(cartRetailer, brandTokens)

        for (cartItem in cartItems) {
            val productOption = productOptionTokenToProductOption.getValue(cartItem.productOptionToken)
            val brandToken = productOption.brandToken

            val isProductOptionPreorderable =
                productOption.orderabilityType == ProductOption.OrderabilityType.PREORDER

            if (cartItem.quantity > 0 &&
                canViewPreordersByBrand[brandToken] != true &&
                isProductOptionPreorderable
            ) {
                val brandName = brandNameForError(brandToken)
                throw CartServiceException(
                    type = CartServiceException.Type.PREORDERABLE_PRODUCT_CANNOT_BE_ADDED,
                    localizedMessage = LocalizedMessage(
                        PREORDERABLE_PRODUCT_CANNOT_BE_ADDED_MESSAGE,
                        brandName,
                    ),
                    debugMessage = "Preorderable product from $brandToken cannot be added to cart",
                )
            }
        }
    }

    private fun brandNameForError(brandToken: Token<BRAND>): String {
        return try {
            dataLoader.loadBrandNames(listOf(brandToken))[brandToken]
        } catch (exception: Exception) {
            logger.warn(
                exception,
                "Failed to load brand name for preorder restriction error",
                CustomLogDetails.metadata("brandToken" to brandToken.id),
            )
            null
        } ?: brandToken.id
    }

    interface DataLoader {
        fun loadCanViewPreorders(
            cartRetailer: CartRetailer?,
            brandTokens: List<Token<BRAND>>,
        ): Map<Token<BRAND>, Boolean>

        fun loadBrandNames(
            brandTokens: Collection<Token<BRAND>>,
        ): Map<Token<BRAND>, String>
    }
}
