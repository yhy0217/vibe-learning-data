package com.faire.pdp.producers.suggested_orders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LastOrderImageResolverTest {
    private val productImage1 = Image(token = "i_p1", url = "product_1.jpg", type = Image.Type.PRODUCT)
    private val productImage2 = Image(token = "i_p2", url = "product_2.jpg", type = Image.Type.PRODUCT)
    private val productImage3 = Image(token = "i_p3", url = "product_3.jpg", type = Image.Type.PRODUCT)

    @Test
    fun `leads with the ordered option's own image, then fills with product images`() {
        val optionImage = Image(token = "i_option", url = "option.jpg", type = Image.Type.PRODUCT)

        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = listOf(listOf(optionImage)),
            productImages = listOf(productImage1, productImage2),
        )

        assertThat(result.map { it.url }).containsExactly("option.jpg", "product_1.jpg")
    }

    @Test
    fun `fills with multiple product images when the ordered option has no image of its own`() {
        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = listOf(listOf()),
            productImages = listOf(productImage1, productImage2, productImage3),
        )

        assertThat(result.map { it.url }).containsExactly("product_1.jpg", "product_2.jpg")
    }

    @Test
    fun `fills with product images when no ordered option images are provided`() {
        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = listOf(),
            productImages = listOf(productImage1, productImage2),
        )

        assertThat(result.map { it.url }).containsExactly("product_1.jpg", "product_2.jpg")
    }

    @Test
    fun `caps the list across many ordered options that each have their own image`() {
        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = listOf(
                listOf(Image(token = "i_1", url = "1.jpg")),
                listOf(Image(token = "i_2", url = "2.jpg")),
                listOf(Image(token = "i_3", url = "3.jpg")),
            ),
            productImages = listOf(productImage1),
        )

        assertThat(result.map { it.url }).containsExactly("1.jpg", "2.jpg")
    }

    @Test
    fun `returns product images once when many ordered options share no image of their own`() {
        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = List(10) { listOf() },
            productImages = listOf(productImage1, productImage2, productImage3),
        )

        assertThat(result.map { it.url }).containsExactly("product_1.jpg", "product_2.jpg")
    }

    @Test
    fun `dedupes by url when an option image is also a product image`() {
        val shared = Image(token = "i_shared", url = "product_1.jpg", type = Image.Type.PRODUCT)

        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = listOf(listOf(shared)),
            productImages = listOf(productImage1, productImage2),
        )

        assertThat(result.map { it.url }).containsExactly("product_1.jpg", "product_2.jpg")
    }

    @Test
    fun `returns no images when neither the options nor the product have any`() {
        val result = LastOrderImageResolver.resolve(
            orderedOptionImages = listOf(listOf()),
            productImages = listOf(),
        )

        assertThat(result).isEmpty()
    }
}
