package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandCatnavNodeImageKeysTest {
    @Test
    fun `sort keys must fit within the UTF-8 byte limit`() {
        assertThat(BrandCatnavNodeImageKeys.isStorableSk("a".repeat(1024))).isTrue()
        assertThat(BrandCatnavNodeImageKeys.isStorableSk("a".repeat(1025))).isFalse()
        assertThat(BrandCatnavNodeImageKeys.isStorableSk("é".repeat(512))).isTrue()
        assertThat(BrandCatnavNodeImageKeys.isStorableSk("é".repeat(512) + "a")).isFalse()
    }

    @Test
    fun `derives the dataset sort key from a node filter key`() {
        // ATS C2: pathIdentifier (category prefix stripped).
        assertThat(BrandCatnavNodeImageKeys.skForFilterKey("category:women|apparel_2")).isEqualTo("women|apparel_2")
        // Preorder season: the longer preorder prefix is stripped (not just `category:`).
        assertThat(BrandCatnavNodeImageKeys.skForFilterKey("category:preorder:fall_2025")).isEqualTo("fall_2025")
        // Special categories: the special name.
        assertThat(BrandCatnavNodeImageKeys.skForFilterKey("category:Bestsellers")).isEqualTo("Bestsellers")
        assertThat(BrandCatnavNodeImageKeys.skForFilterKey("category:New Arrivals")).isEqualTo("New Arrivals")
        // Collections meta node has no category prefix; its key is used as-is.
        assertThat(BrandCatnavNodeImageKeys.skForFilterKey("collections")).isEqualTo("collections")
    }
}
