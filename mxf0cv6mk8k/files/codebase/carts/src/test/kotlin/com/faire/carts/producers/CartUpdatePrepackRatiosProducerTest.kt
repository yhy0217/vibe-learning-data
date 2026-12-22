package com.faire.carts.producers

import com.faire.api.isBadRequest
import com.faire.carts.CartProductOptionForCartUpdateFixture
import com.faire.carts.UpdateRequestCartItem
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdatePrepackRatiosProducerTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val producer = CartUpdatePrepackRatiosProducer(stringTranslator)

    private val productToken = Token.generate<PRODUCT>()
    private val smallOption = CartProductOptionForCartUpdateFixture.create(productToken = productToken)
    private val largeOption = CartProductOptionForCartUpdateFixture.create(productToken = productToken)
    private val productData = CartUpdateProductData(
        productOptionTokenToProductOption = mapOf(smallOption.token to smallOption, largeOption.token to largeOption),
        productTokenToProduct = mapOf(),
    )
    private val prepackToken = Token.generate<PREPACK>()

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers { firstArg() }
        every { stringTranslator.concatenateListWithAnd(any()) } answers { firstArg<List<String>>().joinToString() }
    }

    @Test
    fun `accepts prepack items added in the prepack ratio`() {
        val cartItems = listOf(prepackItem(smallOption.token, 2L), prepackItem(largeOption.token, 4L))

        val result = producer.produces(context(), cartItems, productData, prepackData(prepack()))

        assertThat(result).isEqualTo(CartUpdatePrepackRatiosVerified)
    }

    @Test
    fun `rejects prepack items whose multipliers differ`() {
        val cartItems = listOf(prepackItem(smallOption.token, 2L), prepackItem(largeOption.token, 2L))

        assertThatThrownBy { producer.produces(context(), cartItems, productData, prepackData(prepack())) }
            .isBadRequest("cart.errors.prepack_size_ratios")
    }

    @Test
    fun `rejects a prepack item quantity that is not a multiple of the prepack quantity`() {
        val cartItems = listOf(prepackItem(smallOption.token, 1L), prepackItem(largeOption.token, 3L))

        assertThatThrownBy { producer.produces(context(), cartItems, productData, prepackData(prepack())) }
            .isBadRequest("cart.errors.quantity_not_multiple")
    }

    @Test
    fun `rejects a prepack that is missing one of its published items`() {
        val cartItems = listOf(prepackItem(smallOption.token, 1L))

        assertThatThrownBy { producer.produces(context(), cartItems, productData, prepackData(prepack())) }
            .isBadRequest("cart.errors.missing_prepack")
    }

    @Test
    fun `ignores prepack items whose product option is unpublished`() {
        val prepack = prepack(
            activeItems = listOf(
                CartUpdatePrepackItem(smallOption.token, quantity = 1L, isProductOptionPublished = true),
                CartUpdatePrepackItem(largeOption.token, quantity = 2L, isProductOptionPublished = false),
            ),
        )

        val result = producer.produces(
            context(),
            listOf(prepackItem(smallOption.token, 3L)),
            productData,
            prepackData(prepack),
        )

        assertThat(result).isEqualTo(CartUpdatePrepackRatiosVerified)
    }

    @Test
    fun `rejects an unknown prepack token`() {
        val cartItems = listOf(prepackItem(smallOption.token, 1L))

        assertThatThrownBy { producer.produces(context(), cartItems, productData, prepackData()) }
            .isBadRequest("cart.errors.invalid_collection_token")
    }

    @Test
    fun `allows removing items of an unknown prepack`() {
        val cartItems = listOf(prepackItem(smallOption.token, 0L))

        val result = producer.produces(context(), cartItems, productData, prepackData())

        assertThat(result).isEqualTo(CartUpdatePrepackRatiosVerified)
    }

    @Test
    fun `rejects a draft prepack token`() {
        val cartItems = listOf(prepackItem(smallOption.token, 1L), prepackItem(largeOption.token, 2L))

        assertThatThrownBy {
            producer.produces(context(), cartItems, productData, prepackData(prepack(isPublished = false)))
        }.isBadRequest("cart.errors.invalid_collection_token")
    }

    @Test
    fun `rejects a published prepack that is not sellable`() {
        val cartItems = listOf(prepackItem(smallOption.token, 1L), prepackItem(largeOption.token, 2L))

        assertThatThrownBy {
            producer.produces(context(), cartItems, productData, prepackData(prepack(isSellable = false)))
        }.isBadRequest("cart.errors.prepack_not_sellable")
    }

    @Test
    fun `rejects adding an option of a sellable prepack without its prepack token`() {
        val cartItems = listOf(UpdateRequestCartItem(productOptionToken = smallOption.token, quantity = 1L))

        assertThatThrownBy { producer.produces(context(), cartItems, productData, prepackData(prepack())) }
            .isBadRequest("cart.errors.product_option_prepack")
    }

    @Test
    fun `rejects adding an option only sold in unsellable prepacks when its brand excludes them from sale`() {
        val cartItems = listOf(UpdateRequestCartItem(productOptionToken = smallOption.token, quantity = 1L))
        val prepackData = prepackData(
            prepack(isPublished = false, isSellable = false),
            enableOpenSizingForUnpublishedPrePacks = false,
        )

        assertThatThrownBy { producer.produces(context(), cartItems, productData, prepackData) }
            .isBadRequest("cart.errors.product_option_not_sellable")
    }

    @Test
    fun `allows adding an option only sold in unsellable prepacks when its brand enables open sizing`() {
        val cartItems = listOf(UpdateRequestCartItem(productOptionToken = smallOption.token, quantity = 1L))
        val prepackData = prepackData(
            prepack(isPublished = false, isSellable = false),
            enableOpenSizingForUnpublishedPrePacks = true,
        )

        val result = producer.produces(context(), cartItems, productData, prepackData)

        assertThat(result).isEqualTo(CartUpdatePrepackRatiosVerified)
    }

    @Test
    fun `skips prepack checks for a brand invoice`() {
        val cartItems = listOf(prepackItem(smallOption.token, 1L))

        val result = producer.produces(context(isForBrandInvoice = true), cartItems, productData, prepackData())

        assertThat(result).isEqualTo(CartUpdatePrepackRatiosVerified)
    }

    private fun prepackItem(productOptionToken: Token<PRODUCT_OPTION>, quantity: Long): UpdateRequestCartItem =
        UpdateRequestCartItem(
            productOptionToken = productOptionToken,
            quantity = quantity,
            productCollectionToken = prepackToken,
        )

    private fun prepack(
        isPublished: Boolean = true,
        isSellable: Boolean = isPublished,
        activeItems: List<CartUpdatePrepackItem> = listOf(
            CartUpdatePrepackItem(smallOption.token, quantity = 1L, isProductOptionPublished = true),
            CartUpdatePrepackItem(largeOption.token, quantity = 2L, isProductOptionPublished = true),
        ),
    ): CartUpdatePrepack = CartUpdatePrepack(
        token = prepackToken,
        isPublished = isPublished,
        isSellable = isSellable,
        description = "Prepack",
        activeItems = activeItems,
    )

    private fun prepackData(
        vararg prepacks: CartUpdatePrepack,
        enableOpenSizingForUnpublishedPrePacks: Boolean? = null,
    ): CartUpdatePrepackData = CartUpdatePrepackData(
        prepacks = prepacks.toList(),
        enableOpenSizingForUnpublishedPrePacksByProductToken = listOfNotNull(
            enableOpenSizingForUnpublishedPrePacks?.let { productToken to it },
        ).toMap(),
    )

    private fun context(isForBrandInvoice: Boolean = false): CartUpdateContext = CartUpdateContext(
        cartRetailer = null,
        isForBrandInvoice = isForBrandInvoice,
        isForPurchaseOrder = false,
        bypassPreorderViewFilter = false,
    )
}
