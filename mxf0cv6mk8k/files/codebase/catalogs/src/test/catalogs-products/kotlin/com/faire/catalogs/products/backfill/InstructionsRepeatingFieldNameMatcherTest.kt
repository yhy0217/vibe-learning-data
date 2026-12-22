package com.faire.catalogs.products.backfill

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class InstructionsRepeatingFieldNameMatcherTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        ignoreLeadingAndTrailingWhitespace = false,
        value = [
            "Your name|Your name",
            "  Your name |Your name",
            "Your name|  Your name\t",
            "Your   name|Your name",
            "Your\tname|Your name",
            "Your\u00A0name|Your name",
        ],
    )
    fun `matches instructions that equal the field name up to whitespace`(instructions: String, fieldName: String) {
        assertThat(InstructionsRepeatingFieldNameMatcher.repeatsFieldName(instructions, fieldName)).isTrue()
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        ignoreLeadingAndTrailingWhitespace = false,
        value = [
            "your name|Your name",
            "Yourname|Your name",
            "Your name.|Your name",
            "Add your name|Your name",
            "'   '|'   '",
        ],
    )
    fun `does not match instructions that differ beyond whitespace`(instructions: String, fieldName: String) {
        assertThat(InstructionsRepeatingFieldNameMatcher.repeatsFieldName(instructions, fieldName)).isFalse()
    }

    @ParameterizedTest
    @CsvSource(value = ["''", "Your name"])
    fun `does not match when the field has no name`(instructions: String) {
        assertThat(InstructionsRepeatingFieldNameMatcher.repeatsFieldName(instructions, null)).isFalse()
    }
}
