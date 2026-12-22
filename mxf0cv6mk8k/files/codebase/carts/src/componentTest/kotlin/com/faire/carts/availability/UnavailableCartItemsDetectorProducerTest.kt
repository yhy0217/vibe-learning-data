package com.faire.carts.availability

import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class UnavailableCartItemsDetectorProducerTest {

    private val producer = UnavailableCartItemsDetectorProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val cartItemToken = Token.generate<CART_ITEM>()
    private val prepackToken = Token.generate<PREPACK>()
    private val sizeSOptionToken = Token.generate<PRODUCT_OPTION>()
    private val sizeMOptionToken = Token.generate<PRODUCT_OPTION>()
    private val sizeSCartItemToken = Token.generate<CART_ITEM>()
    private val sizeMCartItemToken = Token.generate<CART_ITEM>()

    @Test
    fun `OOS item detected when availableUnits is zero`() {
        assertThat(produce()).containsEntry(cartItemToken, UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `item with positive available units is not OOS`() {
        val result = produce(
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    availableUnits = InventoryQuantity.Quantity(5),
                    isForSale = true,
                ),
            ),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `prepack with one sold-out size flags every size even when the others have plenty`() {
        val result = producePrepack(prepackItem(Quantity(0)), prepackItem(Quantity(100)))

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                sizeSCartItemToken to UnavailableReason.OUT_OF_STOCK,
                sizeMCartItemToken to UnavailableReason.OUT_OF_STOCK,
            ),
        )
    }

    @Test
    fun `prepack with every size in stock is not OOS`() {
        val result = producePrepack(prepackItem(Quantity(5)), prepackItem(Quantity(5)))

        assertThat(result).isEmpty()
    }

    @Test
    fun `prepack with stock for fewer packs than in the cart but at least one is not OOS`() {
        val result = producePrepack(
            prepackItem(Quantity(2), quantityPerPack = 2L),
            prepackItem(Quantity(100), quantityPerPack = 2L),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `prepack with negative available units on a size is OOS`() {
        val result = producePrepack(prepackItem(Quantity(-4)), prepackItem(Quantity(100)))

        assertThat(result).containsOnlyKeys(sizeSCartItemToken, sizeMCartItemToken)
    }

    @Test
    fun `untracked size neither limits the prepack nor counts as zero`() {
        val result = producePrepack(prepackItem(Untracked), prepackItem(Quantity(1)))

        assertThat(result).isEmpty()
    }

    @Test
    fun `sold-out prepack of a product that allows sales when out of stock is not OOS`() {
        val result = producePrepack(
            prepackItem(Quantity(0)),
            prepackItem(Quantity(0)),
            product = CartProductForCartRetrievalFixture.create(token = productToken, allowSalesWhenOutOfStock = true),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `in-stock prepack of a sales paused product flags every size`() {
        val result = producePrepack(
            prepackItem(Quantity(10)),
            prepackItem(Quantity(10)),
            product = CartProductForCartRetrievalFixture.create(token = productToken, isSalesPaused = true),
        )

        assertThat(result).containsOnlyKeys(sizeSCartItemToken, sizeMCartItemToken)
    }

    @Test
    fun `sold-out display prepack is not OOS`() {
        val result = producePrepack(
            prepackItem(Quantity(0)),
            prepackItem(Quantity(0)),
            product = CartProductForCartRetrievalFixture.create(
                token = productToken,
                merchandisingType = Product.MerchandisingType.DISPLAY,
            ),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `prepack that was not loaded is not OOS`() {
        val result = produce(
            items = prepackSizeItems(),
            productOptions = mapOf(),
            prepacks = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `prepack whose product was not loaded is not OOS`() {
        val result = produce(
            items = prepackSizeItems(),
            products = mapOf(),
            productOptions = mapOf(),
            prepacks = mapOf(prepackToken to prepack(prepackItem(Quantity(0)))),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `sizes of one prepack in separate batches get the same verdict`() {
        val prepacks = mapOf(
            prepackToken to prepack(prepackItem(Quantity(100)), prepackItem(Quantity(0))),
        )

        val batchResults = prepackSizeItems().map { item ->
            produce(items = listOf(item), productOptions = mapOf(), prepacks = prepacks)
        }

        assertThat(batchResults).containsExactly(
            mapOf(sizeSCartItemToken to UnavailableReason.OUT_OF_STOCK),
            mapOf(sizeMCartItemToken to UnavailableReason.OUT_OF_STOCK),
        )
    }

    @Test
    fun `single item next to a sold-out prepack keeps its own verdict`() {
        val result = produce(
            items = listOf(availabilityCheckItem()) + prepackSizeItems(),
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    availableUnits = Quantity(5),
                    isForSale = true,
                ),
            ),
            prepacks = mapOf(prepackToken to prepack(prepackItem(Quantity(0)))),
        )

        assertThat(result).containsOnlyKeys(sizeSCartItemToken, sizeMCartItemToken)
    }

    @Test
    fun `sales paused option is OOS`() {
        val result = produce(
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    availableUnits = InventoryQuantity.Quantity(10),
                    isSalesPaused = true,
                ),
            ),
        )

        assertThat(result).containsEntry(cartItemToken, UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `sales paused product implies OOS even when option is not`() {
        val result = produce(
            products = mapOf(
                productToken to CartProductForCartRetrievalFixture.create(
                    token = productToken,
                    isSalesPaused = true,
                ),
            ),
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    availableUnits = InventoryQuantity.Quantity(10),
                    isSalesPaused = false,
                ),
            ),
        )

        assertThat(result).containsEntry(cartItemToken, UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `deactivated item not marked sales paused is not OOS`() {
        val result = produce(
            productOptions = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    availableUnits = InventoryQuantity.Quantity(10),
                    isForSale = false,
                    isSalesPaused = false,
                ),
            ),
        )

        assertThat(result).isEmpty()
    }

    private fun availabilityCheckItem(): CartItemForAvailabilityCheck = CartItemForAvailabilityCheck(
        cartItemToken = cartItemToken,
        productToken = productToken,
        productOptionToken = productOptionToken,
        prepackToken = null,
    )

    private fun prepackSizeItems(): List<CartItemForAvailabilityCheck> = listOf(
        sizeSCartItemToken to sizeSOptionToken,
        sizeMCartItemToken to sizeMOptionToken,
    ).map { (cartItemToken, optionToken) ->
        CartItemForAvailabilityCheck(
            cartItemToken = cartItemToken,
            productToken = productToken,
            productOptionToken = optionToken,
            prepackToken = prepackToken,
        )
    }

    private fun prepackItem(
        availableUnits: InventoryQuantity,
        quantityPerPack: Long = 1L,
    ): PrepackForAvailabilityCheck.Item = PrepackForAvailabilityCheck.Item(
        availableUnits = availableUnits,
        isSalesPaused = false,
        quantityPerPack = quantityPerPack,
    )

    private fun prepack(vararg items: PrepackForAvailabilityCheck.Item): PrepackForAvailabilityCheck =
        PrepackForAvailabilityCheck(items = items.toList())

    private fun producePrepack(
        vararg items: PrepackForAvailabilityCheck.Item,
        product: CartProductForCartRetrieval = CartProductForCartRetrievalFixture.create(token = productToken),
    ): Map<Token<CART_ITEM>, UnavailableReason> = produce(
        items = prepackSizeItems(),
        products = mapOf(productToken to product),
        productOptions = mapOf(),
        prepacks = mapOf(prepackToken to prepack(*items)),
    )

    private fun produce(
        items: List<CartItemForAvailabilityCheck> = listOf(availabilityCheckItem()),
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval> = mapOf(
            productToken to CartProductForCartRetrievalFixture.create(token = productToken),
        ),
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> = mapOf(
            productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                token = productOptionToken,
                availableUnits = InventoryQuantity.Quantity(0),
                isForSale = true,
            ),
        ),
        prepacks: Map<Token<PREPACK>, PrepackForAvailabilityCheck> = mapOf(),
    ): Map<Token<CART_ITEM>, UnavailableReason> {
        return producer.produces(
            items = items,
            cartProductsByProductToken = products,
            cartProductOptionsByProductOptionToken = productOptions,
            prepacksByToken = prepacks,
        )
    }
}
