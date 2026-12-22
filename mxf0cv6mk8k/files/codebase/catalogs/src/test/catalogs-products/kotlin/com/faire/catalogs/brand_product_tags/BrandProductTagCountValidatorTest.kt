package com.faire.catalogs.brand_product_tags

import com.faire.api.isBadRequest
import com.faire.catalogs.brand_product_tags.service.BrandProductTagCountValidator.requireWithinLimit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class BrandProductTagCountValidatorTest {
    @Test
    fun `accepts a list at the per-product cap`() {
        assertThatCode {
            requireWithinLimit(tagNames = listOf("one", "two"), maxTagsPerProduct = 2)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects a list over the per-product cap`() {
        assertThatThrownBy {
            requireWithinLimit(tagNames = listOf("one", "two", "three"), maxTagsPerProduct = 2)
        }.isBadRequest("Cannot specify more than 2 tags")
    }
}
