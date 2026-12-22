package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Variation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import java.text.Normalizer

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class FaireOnlyProductOptionVariationResolverTest {
    @Test
    fun `backfills a missing variation with the first value from the variation map`() {
        val faireOnlyOption = faireOption(token = "po_1", variations = listOf(Variation(name = "Color", value_ = "Red")))
        val variationMap = variationMap("Color" to listOf("Red"), "Size" to listOf("Small", "Medium"))

        val result = FaireOnlyProductOptionVariationResolver.resolve(
            faireOnlyProductOptions = listOf(faireOnlyOption),
            variationMap = variationMap,
            variationNamesMap = mapOf("Color" to "Color", "Size" to "Size"),
        )

        assertThat(namesToValues(result.getValue("po_1".toToken<PRODUCT_OPTION>())))
            .containsExactlyInAnyOrderEntriesOf(mapOf("Color" to "Red", "Size" to "Small"))
    }

    @Test
    fun `does not add a missing-variation default when the option already has that variation`() {
        val faireOnlyOption = faireOption(
            token = "po_1",
            variations = listOf(Variation(name = "Color", value_ = "Red"), Variation(name = "Size", value_ = "Medium")),
        )
        val variationMap = variationMap("Color" to listOf("Red"), "Size" to listOf("Small", "Medium"))

        val result = FaireOnlyProductOptionVariationResolver.resolve(
            faireOnlyProductOptions = listOf(faireOnlyOption),
            variationMap = variationMap,
            variationNamesMap = mapOf("Color" to "Color", "Size" to "Size"),
        )

        assertThat(namesToValues(result.getValue("po_1".toToken<PRODUCT_OPTION>())))
            .containsExactlyInAnyOrderEntriesOf(mapOf("Color" to "Red", "Size" to "Medium"))
    }

    @Test
    fun `resolves every Faire-only option independently, keyed by its own token`() {
        val firstOption = faireOption(token = "po_1", variations = listOf(Variation(name = "Color", value_ = "Red")))
        val secondOption = faireOption(token = "po_2", variations = listOf(Variation(name = "Color", value_ = "Blue")))
        val variationMap = variationMap("Color" to listOf("Red", "Blue"), "Size" to listOf("Small"))

        val result = FaireOnlyProductOptionVariationResolver.resolve(
            faireOnlyProductOptions = listOf(firstOption, secondOption),
            variationMap = variationMap,
            variationNamesMap = mapOf("Color" to "Color", "Size" to "Size"),
        )

        assertThat(namesToValues(result.getValue("po_1".toToken<PRODUCT_OPTION>()))).containsEntry("Size", "Small")
        assertThat(namesToValues(result.getValue("po_2".toToken<PRODUCT_OPTION>()))).containsEntry("Size", "Small")
    }

    @Test
    fun `maps a Faire variation name to its POS name when they differ only by Unicode normalization form`() {
        val nfcName = "Länge"
        val nfdName = Normalizer.normalize(nfcName, Normalizer.Form.NFD)
        assertThat(nfcName).isNotEqualTo(nfdName)

        val faireOnlyOption = faireOption(token = "po_1", variations = listOf(Variation(name = nfdName, value_ = "Large")))
        val variationMap = variationMap(nfcName to listOf("Small", "Large"))

        val result = FaireOnlyProductOptionVariationResolver.resolve(
            faireOnlyProductOptions = listOf(faireOnlyOption),
            variationMap = variationMap,
            variationNamesMap = mapOf(nfcName to nfcName),
        )

        assertThat(namesToValues(result.getValue("po_1".toToken<PRODUCT_OPTION>()))).containsExactly(entry(nfcName, "Large"))
    }

    private fun faireOption(token: String, variations: List<Variation>): InternalProductOption {
        return InternalProductOption(
            token = token,
            variations = variations,
        )
    }

    private fun variationMap(vararg entries: Pair<String, List<String>>): ProductVariationMap {
        return ProductVariationMap(
            entries = entries.map { (name, values) -> ProductVariationMap.Entry(name = name, values = values) },
        )
    }

    private fun namesToValues(variations: List<ProductVariation>): Map<String, String> {
        return variations.associate { it.name!! to it.value_!! }
    }
}
