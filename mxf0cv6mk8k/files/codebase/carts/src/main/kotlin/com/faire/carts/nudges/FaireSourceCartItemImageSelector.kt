package com.faire.carts.nudges

import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.images.selectPrimaryImage
import com.faire.proto.data.CartItem
import com.faire.proto.data.Image

internal object FaireSourceCartItemImageSelector {
    fun cartItemImage(
        cartData: CartDataWithCartProduct,
        cartItem: CartItem,
    ): Image? {
        val productToken = cartItem.productToken?.toToken<PRODUCT>() ?: return null
        val productOptionToken = cartItem.productOptionToken?.toToken<PRODUCT_OPTION>()
        val optionBestImage = productOptionToken?.let { cartData.productOptions[it]?.bestImage }
        val product = cartData.products[productToken]
        return optionBestImage ?: product?.bestImage ?: product?.images.orEmpty().selectPrimaryImage()
    }

    fun takeRoundRobin(imagesLists: List<List<Image>>, maxImages: Int): List<Image> {
        val result = mutableListOf<Image>()
        var index = 0

        while (result.size < maxImages && imagesLists.any { it.size > index }) {
            for (imageList in imagesLists) {
                if (result.size >= maxImages) break
                if (index < imageList.size) {
                    result.add(imageList[index])
                }
            }
            index++
        }

        return result
    }
}
