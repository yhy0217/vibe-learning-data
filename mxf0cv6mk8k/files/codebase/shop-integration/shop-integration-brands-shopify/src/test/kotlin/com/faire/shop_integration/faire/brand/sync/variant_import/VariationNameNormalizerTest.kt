package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.text.Normalizer

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class VariationNameNormalizerTest {
    @Test
    fun `canonicalize treats different Unicode normalization forms of the same name as equal`() {
        val nfc = "Länge"
        val nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD)

        assertThat(nfc).isNotEqualTo(nfd) // same name, different byte form (NFC vs NFD)
        assertThat(VariationNameNormalizer.canonicalize(nfc))
            .isEqualTo(VariationNameNormalizer.canonicalize(nfd))
    }

    @Test
    fun `canonicalize keeps names that differ by case distinct`() {
        // POS systems are case-sensitive and import preserves the distinction (Color-1 / color-2), so we must not
        // conflate names that differ only by case.
        assertThat(VariationNameNormalizer.canonicalize("Color"))
            .isNotEqualTo(VariationNameNormalizer.canonicalize("color"))
    }

    @Test
    fun `canonicalize keeps genuinely different names distinct`() {
        assertThat(VariationNameNormalizer.canonicalize("Color"))
            .isNotEqualTo(VariationNameNormalizer.canonicalize("Size"))
    }

    @Test
    fun `canonicalizeKeys allows lookup by a differently normalized name`() {
        val nfc = "Länge"
        val nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD)
        val map = mapOf(nfc to 1)

        val canonical = VariationNameNormalizer.canonicalizeKeys(map)

        assertThat(canonical[VariationNameNormalizer.canonicalize(nfd)]).isEqualTo(1)
    }
}
