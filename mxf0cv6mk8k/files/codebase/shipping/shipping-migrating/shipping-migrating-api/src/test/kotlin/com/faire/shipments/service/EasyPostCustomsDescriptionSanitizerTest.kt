package com.faire.shipments.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostCustomsDescriptionSanitizerTest {

    @Test
    fun `sanitizeSpecialCharactersAndNonAlphanumeric strips non-alphanumeric characters`() {
        assertThat("1.50ct Round Certified Lab Diamond Pendant".sanitizeSpecialCharactersAndNonAlphanumeric())
            .isEqualTo("150ct Round Certified Lab Diamond Pendant")
    }

    @Test
    fun `sanitizeSpecialCharacters preserves periods`() {
        assertThat("1.50ct Round Certified Lab Diamond Pendant".sanitizeSpecialCharacters())
            .isEqualTo("1.50ct Round Certified Lab Diamond Pendant")
    }

    @Test
    fun `sanitizeSpecialCharacters still strips accents`() {
        assertThat("Café 1.50ct".sanitizeSpecialCharacters())
            .isEqualTo("Cafe 1.50ct")
    }

    @Test
    fun `sanitizeSpecialCharacters removes emojis but preserves punctuation`() {
        assertThat("1.50ct 💎 Diamond, 14K-Gold!".sanitizeSpecialCharacters())
            .isEqualTo("1.50ct  Diamond, 14K-Gold!")
    }
}
