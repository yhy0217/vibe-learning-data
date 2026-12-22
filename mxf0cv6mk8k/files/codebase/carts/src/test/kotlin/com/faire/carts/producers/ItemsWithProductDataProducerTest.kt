package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ItemsWithProductDataProducerTest {
    private val producer = ItemsWithProductDataProducer()

    @Test
    fun `only the lines with product data are augmented`() {
        val withProductData = CartItemWithoutProductFieldsFixture.create()
        val missingProductData = CartItemWithoutProductFieldsFixture.create()

        val result = producer.produce(
            ProductDataPartition(
                itemsWithProductData = listOf(withProductData),
                itemsMissingProductData = listOf(missingProductData),
            ),
        )

        assertThat(result.cartItemsWithoutProductFields).containsExactly(withProductData)
    }
}
