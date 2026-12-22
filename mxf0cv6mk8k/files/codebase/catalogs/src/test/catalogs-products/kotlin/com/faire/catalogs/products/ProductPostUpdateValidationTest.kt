package com.faire.catalogs.products

import com.faire.catalogs.products.service.ProductPostUpdateValidation
import com.faire.core.cache.WireResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductPostUpdateValidationTest {
    @Test
    fun `uses nonLocalized when the wire result is DynamoLocalized`() {
        val update = ProductPostUpdateValidation.toBrandProductUpdate(
            WireResult.DynamoLocalized(
                message = Product(name = "en:size"),
                nonLocalized = Product(name = "size"),
                localizationIndex = null,
            ),
        )

        assertThat(update.name).isEqualTo("size")
    }

    @Test
    fun `uses message when the wire result is Wired`() {
        val update = ProductPostUpdateValidation.toBrandProductUpdate(
            WireResult.Wired(Product(name = "en:size")),
        )

        assertThat(update.name).isEqualTo("en:size")
    }
}
