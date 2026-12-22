package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.OptionVariationErrorResolver
import com.faire.catalogs.bulk_products.service.key
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue.Code.OPTION_STRUCTURE_CHANGED
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class OptionVariationErrorResolverTest {
    private val stringTranslator = FakeEnglishStringTranslator()

    @Test
    fun `two options with the same option values name the repeated options`() {
        val options = listOf(
            option(variation("Size", "S"), variation("Color", "Gold")),
            option(variation("Size", "S"), variation("Color", "Gold")),
        )

        val error = OptionVariationErrorResolver.resolve(options, stringTranslator)

        assertThat(error?.englishMessage).isEqualTo(
            "This product has the same option more than once: Color = Gold, Size = S. " +
                "Change the option values on one row, or delete the duplicate row.",
        )
        assertThat(error?.code).isEqualTo(OPTION_STRUCTURE_CHANGED)
    }

    @Test
    fun `several options without option names report missing option names`() {
        val error = OptionVariationErrorResolver.resolve(listOf(option(), option()), stringTranslator)

        assertThat(error?.key).isEqualTo("xlsx_bulk_uploader.error.no_option_names")
    }

    @Test
    fun `several options with option names but no values report missing option values`() {
        val options = listOf(option(variation("Size", "")), option(variation("Size", "")))

        val error = OptionVariationErrorResolver.resolve(options, stringTranslator)

        assertThat(error?.key).isEqualTo("xlsx_bulk_uploader.error.option_values_missing")
    }

    @Test
    fun `options with different option names list the names found`() {
        val options = listOf(option(variation("Color", "Red")), option(variation("Couleur", "Bleu")))

        val error = OptionVariationErrorResolver.resolve(options, stringTranslator)

        assertThat(error?.englishMessage).isEqualTo(
            "The rows of this product use different option names (Color, Couleur). " +
                "Use the same option names, in the same order, on every row.",
        )
    }

    @Test
    fun `new option that repeats an option name names the repeated name`() {
        val options = listOf(
            option(variation("Taille", "S"), variation("Taille", "Bleu")),
            option(variation("Taille", "M"), variation("Taille", "Bleu")),
        )

        val error = OptionVariationErrorResolver.resolve(options, stringTranslator)

        assertThat(error?.englishMessage).isEqualTo(
            "This product uses the option name “Taille” more than once. " +
                "Give each option a different name, like Size and Color.",
        )
    }

    @Test
    fun `existing option that already repeats an option name is left for catalogs`() {
        val options = listOf(
            option(variation("Taille", "S"), variation("Taille", "Bleu"), token = "po_existing1"),
            option(variation("Taille", "M"), variation("Taille", "Bleu"), token = "po_existing2"),
        )

        assertThat(OptionVariationErrorResolver.resolve(options, stringTranslator)).isNull()
    }

    @Test
    fun `deleted new option that repeats an option name is ignored`() {
        val options = listOf(
            option(variation("Size", "S")),
            option(variation("Taille", "M"), variation("Taille", "Bleu"), lifecycleState = SOFT_DELETED),
        )

        assertThat(OptionVariationErrorResolver.resolve(options, stringTranslator)).isNull()
    }

    private fun option(
        vararg variations: ProductVariation,
        token: String? = null,
        lifecycleState: LifecycleState? = null,
    ): ProductOption {
        return ProductOption(token = token, lifecycleState = lifecycleState, variations = variations.toList())
    }

    private fun variation(name: String, value: String): ProductVariation = ProductVariation(name = name, value_ = value)
}
