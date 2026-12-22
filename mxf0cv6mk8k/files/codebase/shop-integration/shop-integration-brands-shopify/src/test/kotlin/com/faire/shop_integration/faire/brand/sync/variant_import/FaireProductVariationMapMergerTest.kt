package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.ProductVariationType.COLOR
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Variation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.text.Normalizer

private const val BLUE_SWATCH_IMAGE_TOKEN = "i_blue"
private const val RED_SWATCH_IMAGE_TOKEN = "i_red"

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class FaireProductVariationMapMergerTest {
    @Test
    fun `adds a Faire-only value to the matching POS variation entry`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue"))
        val faireProductOptions = listOf(faireOption(Variation(name = "Color", value_ = "Red")))

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, faireProductOptions)

        assertThat(valuesFor(merged, "Color")).containsExactly("Blue", "Red")
    }

    @Test
    fun `does not duplicate a value that differs from an existing value only by case`() {
        val posProductVariationMap = variationMap("Color" to listOf("Red"))
        val faireProductOptions = listOf(faireOption(Variation(name = "Color", value_ = "red")))

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, faireProductOptions)

        assertThat(valuesFor(merged, "Color")).containsExactly("Red")
    }

    @Test
    fun `deduplicates canonically equal values contributed by different Faire options`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue"))
        val faireProductOptions = listOf(
            faireOption(Variation(name = "Color", value_ = "Red")),
            faireOption(Variation(name = "Color", value_ = "red")),
        )

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, faireProductOptions)

        assertThat(valuesFor(merged, "Color")).containsExactly("Blue", "Red")
    }

    @Test
    fun `ignores variations from soft-deleted Faire options`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue"))
        val faireProductOptions = listOf(
            faireOption(Variation(name = "Color", value_ = "Red"), lifecycleState = SOFT_DELETED),
        )

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, faireProductOptions)

        assertThat(valuesFor(merged, "Color")).containsExactly("Blue")
    }

    @Test
    fun `only adds values to the matching variation entry, leaving other entries untouched`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue"), "Size" to listOf("Small"))
        val faireProductOptions = listOf(faireOption(Variation(name = "Color", value_ = "Red")))

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, faireProductOptions)

        assertThat(valuesFor(merged, "Color")).containsExactly("Blue", "Red")
        assertThat(valuesFor(merged, "Size")).containsExactly("Small")
    }

    @Test
    fun `matches variation names that differ only by Unicode normalization form`() {
        val forms = nfcAndNfdForms("Länge")

        val posProductVariationMap = variationMap(forms.nfc to listOf("Small"))
        val faireProductOptions = listOf(faireOption(Variation(name = forms.nfd, value_ = "Large")))

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, faireProductOptions)

        assertThat(valuesFor(merged, forms.nfc)).containsExactly("Small", "Large")
    }

    @Test
    fun `returns the POS variation map unchanged when there are no Faire-only options`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue"))

        val merged = FaireProductVariationMapMerger.merge(posProductVariationMap, listOf())

        assertThat(valuesFor(merged, "Color")).containsExactly("Blue")
    }

    @Test
    fun `copies existing Faire swatch images onto matching POS values`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue", "Red"))
        val existingFaireVariationMap = variationMapWithImages(
            "Color" to listOf("Blue" to BLUE_SWATCH_IMAGE_TOKEN, "Red" to RED_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(imageTokenFor(merged, "Color", "Blue")).isEqualTo(BLUE_SWATCH_IMAGE_TOKEN)
        assertThat(imageTokenFor(merged, "Color", "Red")).isEqualTo(RED_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `does not attach a swatch image to a newly imported POS value`() {
        val posProductVariationMap = variationMap("Color" to listOf("Blue", "Green"))
        val existingFaireVariationMap = variationMapWithImages(
            "Color" to listOf("Blue" to BLUE_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(valuesFor(merged, "Color")).containsExactly("Blue", "Green")
        assertThat(imageTokenFor(merged, "Color", "Blue")).isEqualTo(BLUE_SWATCH_IMAGE_TOKEN)
        assertThat(imageTokenFor(merged, "Color", "Green")).isNull()
    }

    @Test
    fun `matches existing swatch images case-insensitively`() {
        val posProductVariationMap = variationMap("Color" to listOf("red"))
        val existingFaireVariationMap = variationMapWithImages(
            "Color" to listOf("Red" to RED_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(valuesFor(merged, "Color")).containsExactly("red")
        assertThat(imageTokenFor(merged, "Color", "red")).isEqualTo(RED_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `matches existing swatch images when variation names differ only by Unicode normalization form`() {
        val forms = nfcAndNfdForms("Länge")

        val posProductVariationMap = variationMap(forms.nfc to listOf("Red"))
        val existingFaireVariationMap = variationMapWithImages(
            forms.nfd to listOf("Red" to RED_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(imageTokenFor(merged, forms.nfc, "Red")).isEqualTo(RED_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `matches existing swatch images when variation values differ only by surrounding whitespace`() {
        val posProductVariationMap = variationMap("Color" to listOf("Red ", " Blue"))
        val existingFaireVariationMap = variationMapWithImages(
            "Color" to listOf("Red" to RED_SWATCH_IMAGE_TOKEN, "Blue" to BLUE_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(imageTokenFor(merged, "Color", "Red ")).isEqualTo(RED_SWATCH_IMAGE_TOKEN)
        assertThat(imageTokenFor(merged, "Color", " Blue")).isEqualTo(BLUE_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `matches existing swatch images when Faire variation values have surrounding whitespace`() {
        val posProductVariationMap = variationMap("Color" to listOf("Red"))
        val existingFaireVariationMap = variationMapWithImages(
            "Color" to listOf("Red " to RED_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(imageTokenFor(merged, "Color", "Red")).isEqualTo(RED_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `matches existing swatch images when variation values differ only by Unicode normalization form`() {
        val forms = nfcAndNfdForms("Café")

        val posProductVariationMap = variationMap("Color" to listOf(forms.nfc))
        val existingFaireVariationMap = variationMapWithImages(
            "Color" to listOf(forms.nfd to RED_SWATCH_IMAGE_TOKEN),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(imageTokenFor(merged, "Color", forms.nfc)).isEqualTo(RED_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `keeps the existing Faire variation type on a matching POS entry`() {
        val posProductVariationMap = variationMap("Shade" to listOf("Blue", "Red"))
        val existingFaireVariationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Shade", type = COLOR, values = listOf("Blue", "Red")),
            ),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(typeFor(merged, "Shade")).isEqualTo(COLOR)
    }

    @Test
    fun `keeps the existing Faire variation type and swatch images together`() {
        val posProductVariationMap = variationMap("Shade" to listOf("Blue"))
        val existingFaireVariationMap = variationMapWithImages(
            "Shade" to listOf("Blue" to BLUE_SWATCH_IMAGE_TOKEN),
            type = COLOR,
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(typeFor(merged, "Shade")).isEqualTo(COLOR)
        assertThat(imageTokenFor(merged, "Shade", "Blue")).isEqualTo(BLUE_SWATCH_IMAGE_TOKEN)
    }

    @Test
    fun `matches the existing Faire variation type when variation names differ only by Unicode normalization form`() {
        val forms = nfcAndNfdForms("Tönung")

        val posProductVariationMap = variationMap(forms.nfc to listOf("Red"))
        val existingFaireVariationMap = ProductVariationMap(
            entries = listOf(ProductVariationMap.Entry(name = forms.nfd, type = COLOR, values = listOf("Red"))),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(typeFor(merged, forms.nfc)).isEqualTo(COLOR)
    }

    @Test
    fun `leaves the type unset for a POS entry with no matching Faire entry`() {
        val posProductVariationMap = variationMap("Shade" to listOf("Blue"), "Material" to listOf("Cotton"))
        val existingFaireVariationMap = ProductVariationMap(
            entries = listOf(ProductVariationMap.Entry(name = "Shade", type = COLOR, values = listOf("Blue"))),
        )

        val merged = mergePreservingImages(posProductVariationMap, existingFaireVariationMap)

        assertThat(typeFor(merged, "Material")).isNull()
    }

    private fun mergePreservingImages(
        posProductVariationMap: ProductVariationMap,
        existingFaireVariationMap: ProductVariationMap,
    ): ProductVariationMap {
        return FaireProductVariationMapMerger.merge(
            posProductVariationMap = posProductVariationMap,
            faireProductOptions = listOf(),
            existingFaireVariationMap = existingFaireVariationMap,
        )
    }

    private fun variationMap(vararg entries: Pair<String, List<String>>): ProductVariationMap {
        return ProductVariationMap(
            entries = entries.map { (name, values) -> ProductVariationMap.Entry(name = name, values = values) },
        )
    }

    private fun faireOption(
        vararg variations: Variation,
        lifecycleState: LifecycleState = PUBLISHED,
    ): InternalProductOption {
        return InternalProductOption(
            lifecycleState = lifecycleState,
            variations = variations.toList(),
        )
    }

    private data class NormalizationForms(val nfc: String, val nfd: String)

    private fun nfcAndNfdForms(text: String): NormalizationForms {
        val forms = NormalizationForms(
            nfc = Normalizer.normalize(text, Normalizer.Form.NFC),
            nfd = Normalizer.normalize(text, Normalizer.Form.NFD),
        )
        assertThat(forms.nfc).isNotEqualTo(forms.nfd)
        return forms
    }

    private fun valuesFor(variationMap: ProductVariationMap, name: String): List<String> {
        return variationMap.entries.single { it.name == name }.values
    }

    private fun typeFor(variationMap: ProductVariationMap, name: String): ProductVariationType? {
        return variationMap.entries.single { it.name == name }.type
    }

    private fun variationMapWithImages(
        vararg entries: Pair<String, List<Pair<String, String?>>>,
        type: ProductVariationType? = null,
    ): ProductVariationMap {
        return ProductVariationMap(
            entries = entries.map { (name, values) ->
                ProductVariationMap.Entry(
                    name = name,
                    type = type,
                    values = values.map { it.first },
                    entryValues = values.map { (value, imageToken) ->
                        ProductVariationMap.Entry.Value(
                            value_ = value,
                            image = imageToken?.let { Image(token = it) },
                        )
                    },
                )
            },
        )
    }

    private fun imageTokenFor(variationMap: ProductVariationMap, name: String, value: String): String? {
        return variationMap.entries.single { it.name == name }
            .entryValues
            .single { it.value_ == value }
            .image
            ?.token
    }
}
