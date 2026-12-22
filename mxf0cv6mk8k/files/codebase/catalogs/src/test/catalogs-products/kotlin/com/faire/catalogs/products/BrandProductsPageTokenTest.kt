package com.faire.catalogs.products

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.products.service.BrandProductsPageToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BrandProductsPageTokenTest {
    private val gson = Gson()

    @Test
    fun `decodeFromPageToken throws IllegalArgumentException on malformed base64`() {
        assertThatThrownBy { BrandProductsPageToken.decodeFromPageToken(gson, "not-valid-base64!!!") }
            .isIllegalArgumentException("Invalid page token")
    }

    @Test
    fun `decodeFromPageToken throws IllegalArgumentException when payload decodes to null`() {
        // "bnVsbA" is the URL-safe base64 encoding of the literal string "null".
        assertThatThrownBy { BrandProductsPageToken.decodeFromPageToken(gson, "bnVsbA") }
            .isIllegalArgumentException("Invalid page token")
    }
}
