package com.faire.catalogs.prepack

import com.faire.api.isBadRequest
import com.faire.catalogs.prepack.service.PrepackRequestProtoValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PREPACKS)
internal class PrepackRequestProtoValidatorTest {
    @Test
    fun `badRequest is thrown if the collection to be created or updated is not of type PPREPACK`() {
        assertThatThrownBy {
            PrepackRequestProtoValidator.validate(listOf(createPrepack().copy(type = ProductCollection.Type.TYPE_UNKNOWN)))
        }.isBadRequest("Request should only be used for prepacks")
    }

    @Test
    fun `badRequest is thrown when creating duplicate prepacks`() {
        val collection = createPrepack()
        assertThatThrownBy {
            PrepackRequestProtoValidator.validate(listOf(collection, collection))
        }.isBadRequest("Multiple prepacks cannot have the same style, size run and quantities")
    }

    @Test
    fun `badRequest is thrown when brandToken is not set`() {
        assertThatThrownBy {
            PrepackRequestProtoValidator.validate(listOf(createPrepack().copy(brandToken = null)))
        }.isBadRequest("Brand token must be set")
    }

    private fun createPrepack(): ProductCollection {
        return ProductCollection(
            name = "Test Prepack 1",
            token = "token",
            type = ProductCollection.Type.PREPACK,
            items = listOf(
                ProductCollectionItem(
                    productOptionToken = "productOptionToken",
                    quantity = 1,
                ),
            ),
        )
    }
}
