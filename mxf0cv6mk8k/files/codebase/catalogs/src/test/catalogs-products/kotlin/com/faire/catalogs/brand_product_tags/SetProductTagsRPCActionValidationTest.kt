package com.faire.catalogs.brand_product_tags

import com.faire.api.isBadRequest
import com.faire.catalogs.brand_product_tags.endpoint.SetProductTagsRPCAction.Companion.validateTagNames
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class SetProductTagsRPCActionValidationTest {
    @Test
    fun `accepts unique hyphenated names within the cap`() {
        assertThatCode {
            validateTagNames(tagNames = listOf("summer", "bestseller"), maxTagsPerProduct = 2)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects duplicate names`() {
        assertThatThrownBy {
            validateTagNames(tagNames = listOf("summer", "summer"), maxTagsPerProduct = 2)
        }.isBadRequest("Cannot specify duplicate tags")
    }

    @Test
    fun `rejects names that differ only by case`() {
        assertThatThrownBy {
            validateTagNames(tagNames = listOf("Summer", "summer"), maxTagsPerProduct = 2)
        }.isBadRequest("Cannot specify duplicate tags")
    }

    @Test
    fun `accepts names with spaces and underscores`() {
        assertThatCode {
            validateTagNames(tagNames = listOf("bad tag", "updated_tag"), maxTagsPerProduct = 2)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects more names than the per-product cap`() {
        assertThatThrownBy {
            validateTagNames(tagNames = listOf("one", "two", "three"), maxTagsPerProduct = 2)
        }.isBadRequest("Cannot specify more than 2 tags")
    }
}
