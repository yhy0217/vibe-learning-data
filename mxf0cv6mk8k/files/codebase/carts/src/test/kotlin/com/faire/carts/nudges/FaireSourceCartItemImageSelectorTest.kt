package com.faire.carts.nudges

import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceCartItemImageSelectorTest {
    @Test
    fun `takeRoundRobin interleaves images across brands until max is reached`() {
        val images = FaireSourceCartItemImageSelector.takeRoundRobin(
            imagesLists = listOf(
                listOf(Image(url = "brand1-item1"), Image(url = "brand1-item2"), Image(url = "brand1-item3")),
                listOf(Image(url = "brand2-item1")),
                listOf(Image(url = "brand3-item1"), Image(url = "brand3-item2")),
            ),
            maxImages = 5,
        )

        assertThat(images.map { it.url }).containsExactly(
            "brand1-item1",
            "brand2-item1",
            "brand3-item1",
            "brand1-item2",
            "brand3-item2",
        )
    }

    @Test
    fun `cartItemImage prefers option bestImage`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val optionImage = Image(url = "option-image")
        val productImage = Image(url = "product-image")

        val cartData = cartData(
            productToken = productToken,
            productOptionToken = productOptionToken,
            productBestImage = productImage,
            optionBestImage = optionImage,
        )

        val result = FaireSourceCartItemImageSelector.cartItemImage(
            cartData = cartData,
            cartItem = CartItemFixture.create(
                productToken = productToken,
                productOptionToken = productOptionToken,
            ),
        )

        assertThat(result?.url).isEqualTo("option-image")
    }

    @Test
    fun `cartItemImage falls back to product bestImage when option bestImage is missing`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val productImage = Image(url = "product-best-image")

        val cartData = cartData(
            productToken = productToken,
            productOptionToken = productOptionToken,
            productBestImage = productImage,
            optionBestImage = null,
        )

        val result = FaireSourceCartItemImageSelector.cartItemImage(
            cartData = cartData,
            cartItem = CartItemFixture.create(
                productToken = productToken,
                productOptionToken = productOptionToken,
            ),
        )

        assertThat(result?.url).isEqualTo("product-best-image")
    }

    @Test
    fun `cartItemImage falls back to product images when bestImage is missing`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val productListImage = Image(url = "product-list-image", type = Image.Type.HERO)

        val cartData = cartData(
            productToken = productToken,
            productOptionToken = productOptionToken,
            productBestImage = null,
            optionBestImage = null,
            productImages = listOf(productListImage),
        )

        val result = FaireSourceCartItemImageSelector.cartItemImage(
            cartData = cartData,
            cartItem = CartItemFixture.create(
                productToken = productToken,
                productOptionToken = productOptionToken,
            ),
        )

        assertThat(result?.url).isEqualTo("product-list-image")
    }

    @Test
    fun `cartItemImage returns null when no image is available`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val cartData = cartData(
            productToken = productToken,
            productOptionToken = productOptionToken,
            productBestImage = null,
            optionBestImage = null,
            productImages = listOf(),
        )

        val result = FaireSourceCartItemImageSelector.cartItemImage(
            cartData = cartData,
            cartItem = CartItemFixture.create(
                productToken = productToken,
                productOptionToken = productOptionToken,
            ),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `cartItemImage returns option bestImage when product is missing from cart data`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandToken = Token.generate<BRAND>()
        val optionImage = Image(url = "option-image-without-product")

        val cartData = CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = listOf(),
            brandCarts = listOf(),
            brands = mapOf(),
            products = mapOf(),
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    brandToken = brandToken,
                    bestImage = optionImage,
                ),
            ),
        )

        val result = FaireSourceCartItemImageSelector.cartItemImage(
            cartData = cartData,
            cartItem = CartItemFixture.create(
                productToken = productToken,
                productOptionToken = productOptionToken,
            ),
        )

        assertThat(result?.url).isEqualTo("option-image-without-product")
    }

    private fun cartData(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        productBestImage: Image?,
        optionBestImage: Image?,
        productImages: List<Image> = listOf(),
    ): CartDataWithCartProduct {
        val brandToken = Token.generate<BRAND>()
        return CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = listOf(),
            brandCarts = listOf(),
            brands = mapOf(),
            products = mapOf(
                productToken to CartProductForCartRetrievalFixture.create(
                    token = productToken,
                    brandToken = brandToken,
                    bestImage = productBestImage,
                    images = productImages,
                ),
            ),
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    brandToken = brandToken,
                    bestImage = optionBestImage,
                ),
            ),
        )
    }
}
