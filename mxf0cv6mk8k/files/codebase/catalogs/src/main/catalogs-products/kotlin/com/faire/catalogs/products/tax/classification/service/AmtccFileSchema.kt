package com.faire.catalogs.products.tax.classification.service

private const val MAX_ATTRIBUTE_SLOTS = 30

/**
 * AMTCC file schema constants for product classification submissions.
 * Aligns with manual CSV: fixed columns A–K, then 30 × 4 attribute columns (L–EB).
 */
internal object AmtccFileSchema {

    /**
     * Product options CSV: column order and header names per manual CSV.
     * Required for SFTP upload to AMTCC.
     */
    object ProductOptions {
        const val TAXONOMY_TYPE_NAME = "taxonomy_type_name"
        const val PRODUCT_TOKEN = "product_token"
        const val BRAND_TOKEN = "brand_token"
        const val PRODUCT_OPTION_TOKEN = "product_option_token"
        const val PRODUCT_OPTION_NAME = "product_option_name"
        const val GLOBAL_TRADE_ITEM_NUMBER = "global_trade_item_number"
        const val TARIFF_CODE = "tariff_code"
        const val SKU = "sku"
        const val PRODUCT_NAME = "product_name"
        const val PRODUCT_DESCRIPTION = "product_description"
        const val SHORT_DESCRIPTION_ENGLISH = "short_description_english"

        fun attributeSlugHeader(index: Int): String = "attribute_slug_$index"
        fun attributeNameHeader(index: Int): String = "attribute_name_$index"
        fun attributeLanguageHeader(index: Int): String = "language_$index"
        fun attributeValueHeader(index: Int): String = "attribute_value_$index"

        /** Header row order for CSV generation. */
        val HEADER_ORDER: List<String> = buildList {
            add(TAXONOMY_TYPE_NAME)
            add(PRODUCT_TOKEN)
            add(BRAND_TOKEN)
            add(PRODUCT_OPTION_TOKEN)
            add(PRODUCT_OPTION_NAME)
            add(GLOBAL_TRADE_ITEM_NUMBER)
            add(TARIFF_CODE)
            add(SKU)
            add(PRODUCT_NAME)
            add(PRODUCT_DESCRIPTION)
            add(SHORT_DESCRIPTION_ENGLISH)
            for (i in 1..MAX_ATTRIBUTE_SLOTS) {
                add(attributeSlugHeader(i))
                add(attributeNameHeader(i))
                add(attributeLanguageHeader(i))
                add(attributeValueHeader(i))
            }
        }

        /** Required fields for validation (must be non-empty where applicable). */
        val REQUIRED_FIELDS: Set<String> = setOf(
            PRODUCT_TOKEN,
            PRODUCT_OPTION_TOKEN,
            PRODUCT_NAME,
            TAXONOMY_TYPE_NAME,
        )
    }

    /**
     * Category CSV: tt_token | taxonomy type name | tax code
     */
    object Category {
        const val TT_TOKEN = "tt_token"
        const val TAXONOMY_TYPE_NAME = "taxonomy_type_name"
        const val TAX_CODE = "tax_code"

        val HEADER_ORDER: List<String> = listOf(
            TT_TOKEN,
            TAXONOMY_TYPE_NAME,
            TAX_CODE,
        )

        val REQUIRED_FIELDS: Set<String> = setOf(
            TT_TOKEN,
            TAX_CODE,
        )
    }
}
