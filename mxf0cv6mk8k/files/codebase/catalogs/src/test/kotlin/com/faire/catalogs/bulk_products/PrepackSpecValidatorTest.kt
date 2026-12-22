package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.PrePackSpec
import com.faire.catalogs.bulk_products.service.SizeAndQuantity
import com.faire.catalogs.bulk_products.validators.service.PrepackSpecValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PrepackSpecValidatorTest {
    @Test
    fun `valid prepacks with distinct keys and continuous sizes return null`() {
        val prepacks = listOf(spec("Pack A", "S" to 1, "M" to 2), spec("Pack B", "L" to 1, "XL" to 2))
        val options = options("S", "M", "L", "XL")

        assertThat(PrepackSpecValidator.validate(prepacks, options)).isNull()
    }

    @Test
    fun `duplicate prepack keys return DuplicateKeys with the offending key`() {
        val prepacks = listOf(spec("Pack A", "S" to 1, "M" to 2), spec("Pack A", "S" to 1, "M" to 2))
        val options = options("S", "M")

        val error = PrepackSpecValidator.validate(prepacks, options)

        assertThat(error).isInstanceOf(PrepackSpecValidator.Error.DuplicateKeys::class.java)
        val duplicate = error as PrepackSpecValidator.Error.DuplicateKeys
        assertThat(duplicate.keys).containsExactly("Pack A 1–2; S–M")
    }

    @Test
    fun `prepack with sizes not present on the product returns MissingContinuousSizes`() {
        val prepacks = listOf(spec("Pack A", "S" to 1, "XXL" to 2))
        val options = options("S", "M", "L", "XL")

        val error = PrepackSpecValidator.validate(prepacks, options)

        assertThat(error).isInstanceOf(PrepackSpecValidator.Error.MissingContinuousSizes::class.java)
        val missing = error as PrepackSpecValidator.Error.MissingContinuousSizes
        assertThat(missing.prepackKey).isEqualTo("Pack A 1–2; S–XXL")
        assertThat(missing.availableSizes).isEqualTo("S–M–L–XL")
    }

    @Test
    fun `rejects a prepack whose sizes are not contiguous in the product variation map`() {
        // Product has only "XS" and "M" (no "S"); the prepack asks for "S–M".
        // A naive substring check against the joined "XS–M" would accept "S–M" because the
        // substring appears across the "XS" / "M" boundary. The structural sublist check
        // rejects it.
        val prepacks = listOf(spec("Pack A", "S" to 1, "M" to 2))
        val options = options("XS", "M")

        val error = PrepackSpecValidator.validate(prepacks, options)

        assertThat(error).isInstanceOf(PrepackSpecValidator.Error.MissingContinuousSizes::class.java)
        val missing = error as PrepackSpecValidator.Error.MissingContinuousSizes
        assertThat(missing.prepackKey).isEqualTo("Pack A 1–2; S–M")
        assertThat(missing.availableSizes).isEqualTo("XS–M")
    }

    @Test
    fun `two prepacks with the same sizes in different order return SizeOrderDisagrees`() {
        val prepacks = listOf(spec("Pack A", "S" to 1, "M" to 2), spec("Pack B", "M" to 2, "S" to 1))
        val options = options("S", "M")

        val error = PrepackSpecValidator.validate(prepacks, options)

        assertThat(error).isInstanceOf(PrepackSpecValidator.Error.SizeOrderDisagrees::class.java)
        val disagree = error as PrepackSpecValidator.Error.SizeOrderDisagrees
        assertThat(disagree.prepackKey).isEqualTo("Pack A 1–2; S–M")
        assertThat(disagree.otherPrepackKey).isEqualTo("Pack B 2–1; M–S")
    }

    private fun spec(styleName: String, vararg sizes: Pair<String, Long>): PrePackSpec =
        PrePackSpec(
            styleName = styleName,
            sizesAndQuantities = sizes.map { SizeAndQuantity(sizeValue = it.first, quantity = it.second) },
            status = null,
        )

    private fun options(vararg sizes: String): List<ProductOption> =
        sizes.map { ProductOption(variations = listOf(ProductVariation(name = "Size", value_ = it))) }
}
