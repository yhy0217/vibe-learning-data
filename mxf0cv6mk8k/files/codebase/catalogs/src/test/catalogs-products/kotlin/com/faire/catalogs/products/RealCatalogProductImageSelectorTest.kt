package com.faire.catalogs.products

import com.faire.catalogs.products.service.RealCatalogProductImageSelector
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class RealCatalogProductImageSelectorTest {
    @Test
    fun `selectProductImage prefers direct product image before option hero fallback`() {
        val product = Product(
            images = listOf(image(type = Image.Type.PRODUCT, url = "product")),
            options = listOf(
                ProductOption(
                    images = listOf(image(type = Image.Type.HERO, url = "option")),
                ),
            ),
        )

        assertThat(RealCatalogProductImageSelector.selectProductImage(product)?.url).isEqualTo("product")
    }

    @Test
    fun `selectProductImage falls back to option image when product has no images`() {
        val product = Product(
            images = listOf(),
            options = listOf(
                ProductOption(
                    images = listOf(image(type = Image.Type.HERO, url = "option")),
                ),
            ),
        )

        assertThat(RealCatalogProductImageSelector.selectProductImage(product)?.url).isEqualTo("option")
    }

    private fun image(type: Image.Type, url: String): Image {
        return Image(
            type = type,
            url = url,
        )
    }
}
