package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import java.text.Normalizer

/**
 * Canonicalizes product variation (option attribute) names for matching between Faire and POS data.
 *
 * Faire and the POS system can store the same human-readable name with different byte representations. The cause we
 * have observed is differing Unicode normalization forms: e.g. "Länge" stored as NFC (U+00E4 for "ä") on one side and
 * NFD (U+0061 U+0308) on the other. A raw [String] comparison treats these as distinct, which incorrectly flags a
 * variation as "Faire-only" and pauses variant import for the entire product (see [BrandProductOptionsImportValidator]),
 * and would make the Faire-to-POS name lookups in [BrandPosProductOptionImporter] throw.
 *
 * We deliberately normalize only Unicode form, NOT case or whitespace: POS systems (e.g. Shopify) treat variation
 * names case-sensitively, and import preserves that distinction by suffixing collisions (e.g. "Color"/"color" ->
 * "Color-1"/"color-2", see [com.faire.shop_integration.converters.ShopifyToFaireProductConverter]). Lowercasing here
 * would conflate names that are intentionally distinct. This is used for matching only; original names are always
 * preserved for storage and display.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal object VariationNameNormalizer {
    fun canonicalize(name: String): String {
        return Normalizer.normalize(name, Normalizer.Form.NFC)
    }

    /**
     * Re-keys [map] by canonicalized variation name so it can be looked up with a name from the other system without
     * being sensitive to normalization, case, or whitespace differences.
     */
    fun <V> canonicalizeKeys(map: Map<String, V>): Map<String, V> {
        return map.mapKeys { (name, _) -> canonicalize(name) }
    }
}
