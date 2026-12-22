package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.UserTranslatedString
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductProducerTest {

    private val producer = ProductProducer()

    @Test
    fun `produces returns the enhanced product untouched`() {
        val product = Product(token = "p_1", name = "A product")

        val produced = producer.produces(enhancedProductData(product))

        assertThat(produced).isSameAs(product)
    }

    @Test
    fun `produces does not substitute a default for a product with no options`() {
        val product = Product(token = "p_2")

        assertThat(producer.produces(enhancedProductData(product)).options).isEmpty()
    }

    private fun enhancedProductData(product: Product): EnhancedProductProducer.EnhancedProductData {
        return EnhancedProductProducer.EnhancedProductData(
            product = product,
            capitalizedProductName = UserTranslatedString(translated = "A product"),
            capitalizedProductDescription = null,
            madeIn = null,
        )
    }
}
