package com.faire.catalogs.products.tax.classification.service

/**
 * Parsed rows from AMTCC classification response files (Avalara outbound).
 * Two file types: product option results and category results.
 */

/**
 * One row from the product option classification result CSV.
 * Columns: taxonomy_type_name, product_token, brand_token, product_option_token,
 * product_option_name, sku, product_name, product_description,
 * short_description_english, recommended_avatax_code, recommended_avatax_code_description
 */
data class AmtccProductOptionResultRow(
    val productOptionToken: String,
    val recommendedAvataxCode: String,
    val recommendedAvataxCodeDescription: String,
)

/**
 * One row from the category classification result CSV.
 * Columns: taxonomy_type_token, TaxCode, TaxCode Description
 */
data class AmtccCategoryResultRow(
    val taxonomyTypeToken: String,
    val taxCode: String,
    val taxCodeDescription: String,
)
