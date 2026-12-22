package com.faire.layout.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbProductEnglishTextTest {
    @Test
    fun `prefers non-blank machine-translated English name and description`() {
        val dbProduct = DbProduct().apply {
            name = "Tasse en gres"
            description = "Tasse faite a la main."
            machineTranslatedEnglishName = "Stoneware mug"
            machineTranslatedEnglishDescription = "Hand-thrown mug."
        }

        assertThat(dbProduct.getEnglishName()).isEqualTo("Stoneware mug")
        assertThat(dbProduct.getEnglishDescription()).isEqualTo("Hand-thrown mug.")
    }

    @Test
    fun `falls back to original name and description when machine-translated text is empty or whitespace`() {
        val dbProduct = DbProduct().apply {
            name = "Original mug"
            description = "Original mug description."
            machineTranslatedEnglishName = ""
            machineTranslatedEnglishDescription = "   "
        }

        assertThat(dbProduct.getEnglishName()).isEqualTo("Original mug")
        assertThat(dbProduct.getEnglishDescription()).isEqualTo("Original mug description.")
    }

    @Test
    fun `falls back to original name and null description when machine-translated text is blank and description is null`() {
        val dbProduct = DbProduct().apply {
            name = "Original mug"
            description = null
            machineTranslatedEnglishName = "  "
            machineTranslatedEnglishDescription = ""
        }

        assertThat(dbProduct.getEnglishName()).isEqualTo("Original mug")
        assertThat(dbProduct.getEnglishDescription()).isNull()
    }
}
