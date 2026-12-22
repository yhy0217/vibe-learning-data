package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PrepackRecipeTest {
    private val optionA = "po_aaa".toToken<PRODUCT_OPTION>()
    private val optionB = "po_bbb".toToken<PRODUCT_OPTION>()
    private val optionC = "po_ccc".toToken<PRODUCT_OPTION>()

    @Test
    fun `toCanonicalString sorts options by token id`() {
        val recipe = PrepackRecipe(
            quantitiesByOption = linkedMapOf(
                optionC to 2L,
                optionA to 1L,
                optionB to 4L,
            ),
        )

        assertThat(recipe.toCanonicalString()).isEqualTo("po_aaa:1,po_bbb:4,po_ccc:2")
    }

    @Test
    fun `parse and equality ignore insertion order`() {
        val first = PrepackRecipe.parse("po_ccc:2,po_aaa:1,po_bbb:4")
        val second = PrepackRecipe(
            quantitiesByOption = mapOf(
                optionA to 1L,
                optionB to 4L,
                optionC to 2L,
            ),
        )

        assertThat(first).isEqualTo(second)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
        assertThat(first.toCanonicalString()).isEqualTo("po_aaa:1,po_bbb:4,po_ccc:2")
    }

    @Test
    fun `constructor rejects empty map and non-positive quantities`() {
        assertThatThrownBy { PrepackRecipe(mapOf()) }
            .isInstanceOf(IllegalArgumentException::class.java)

        assertThatThrownBy { PrepackRecipe(mapOf(optionA to 0L)) }
            .isInstanceOf(IllegalArgumentException::class.java)

        assertThatThrownBy { PrepackRecipe(mapOf(optionA to -2L)) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `parse rejects invalid strings and duplicate options`() {
        assertThatThrownBy { PrepackRecipe.parse("") }
            .isInstanceOf(IllegalArgumentException::class.java)

        assertThatThrownBy { PrepackRecipe.parse("   ") }
            .isInstanceOf(IllegalArgumentException::class.java)

        assertThatThrownBy { PrepackRecipe.parse("po_aaa") }
            .isInstanceOf(IllegalArgumentException::class.java)

        assertThatThrownBy { PrepackRecipe.parse("po_aaa:abc") }
            .isInstanceOf(IllegalArgumentException::class.java)

        assertThatThrownBy { PrepackRecipe.parse("po_aaa:2,po_aaa:3") }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `converter round-trips recipe and handles null or blank`() {
        val converter = PrepackRecipeConverter()
        val recipe = PrepackRecipe(mapOf(optionB to 3L, optionA to 1L))

        val dbValue = converter.convertToDatabaseColumn(recipe)
        assertThat(dbValue).isEqualTo("po_aaa:1,po_bbb:3")
        assertThat(converter.convertToEntityAttribute(dbValue)).isEqualTo(recipe)

        assertThat(converter.convertToDatabaseColumn(null)).isNull()
        assertThat(converter.convertToEntityAttribute(null)).isNull()
        assertThat(converter.convertToEntityAttribute("  ")).isNull()
    }
}
