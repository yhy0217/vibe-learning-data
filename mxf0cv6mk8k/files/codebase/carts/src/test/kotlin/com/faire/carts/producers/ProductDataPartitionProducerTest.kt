package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartItemWithoutProductFields
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ProductDataPartitionProducerTest {
    private val producer = ProductDataPartitionProducer()
    private val loadedProducts = mutableListOf<CartProductForCartRetrieval>()
    private val loadedProductOptions = mutableListOf<CartProductOptionForCartRetrieval>()

    @Test
    fun `every line is kept and none is missing when the option is off`() {
        val lines = listOf(loadedLine(), lineMissingProduct(), lineMissingOption())

        val partition = produce(lines, skipItemsMissingProductData = false)

        assertThat(partition).isEqualTo(
            ProductDataPartition(itemsWithProductData = lines, itemsMissingProductData = listOf()),
        )
    }

    @Test
    fun `lines whose product or option is missing are split off in order when the option is on`() {
        val first = loadedLine()
        val missingProduct = lineMissingProduct()
        val second = loadedLine()
        val missingOption = lineMissingOption()
        val third = loadedLine()

        val partition = produce(
            listOf(first, missingProduct, second, missingOption, third),
            skipItemsMissingProductData = true,
        )

        assertThat(partition).isEqualTo(
            ProductDataPartition(
                itemsWithProductData = listOf(first, second, third),
                itemsMissingProductData = listOf(missingProduct, missingOption),
            ),
        )
    }

    private fun produce(
        lines: List<CartItemWithoutProductFields>,
        skipItemsMissingProductData: Boolean,
    ) = producer.produce(
        cartItemsWithoutProductFields = lines,
        cartProducts = loadedProducts.associateBy { it.token },
        cartProductOptions = loadedProductOptions.associateBy { it.token },
        skipItemsMissingProductData = skipItemsMissingProductData,
    )

    private fun loadedLine(): CartItemWithoutProductFields {
        val product = CartProductForCartRetrievalFixture.create()
        val productOption = CartProductOptionForCartRetrievalFixture.create()
        loadedProducts += product
        loadedProductOptions += productOption
        return CartItemWithoutProductFieldsFixture.create(
            productToken = product.token,
            productOptionToken = productOption.token,
        )
    }

    private fun lineMissingProduct(): CartItemWithoutProductFields {
        val productOption = CartProductOptionForCartRetrievalFixture.create()
        loadedProductOptions += productOption
        return CartItemWithoutProductFieldsFixture.create(
            productToken = Token.generate(),
            productOptionToken = productOption.token,
        )
    }

    private fun lineMissingOption(): CartItemWithoutProductFields {
        val product = CartProductForCartRetrievalFixture.create()
        loadedProducts += product
        return CartItemWithoutProductFieldsFixture.create(
            productToken = product.token,
            productOptionToken = Token.generate(),
        )
    }
}
