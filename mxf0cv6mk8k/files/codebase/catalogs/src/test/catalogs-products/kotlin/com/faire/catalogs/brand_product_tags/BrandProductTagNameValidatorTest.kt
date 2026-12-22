package com.faire.catalogs.brand_product_tags

import com.faire.api.isBadRequest
import com.faire.catalogs.brand_product_tags.service.BrandProductTagNameValidator.MAX_BRAND_PRODUCT_TAG_NAME_LENGTH
import com.faire.catalogs.brand_product_tags.service.BrandProductTagNameValidator.requireValidNames
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class BrandProductTagNameValidatorTest {
    @Test
    fun `accepts a non-blank name within the length limit`() {
        assertThatCode {
            requireValidNames(listOf("a".repeat(MAX_BRAND_PRODUCT_TAG_NAME_LENGTH)))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects a blank name`() {
        assertThatThrownBy {
            requireValidNames(listOf(""))
        }.isBadRequest("Tag name must not be blank or null")
    }

    @Test
    fun `rejects a name over the max length`() {
        assertThatThrownBy {
            requireValidNames(listOf("a".repeat(MAX_BRAND_PRODUCT_TAG_NAME_LENGTH + 1)))
        }.isBadRequest(
            "Tag name must be less than or equal to $MAX_BRAND_PRODUCT_TAG_NAME_LENGTH characters",
        )
    }
}
