package com.faire.catalogs.products.tax.classification.service

private const val MAX_ATTRIBUTE_SLOTS = 30

/**
 * One product taxonomy attribute entry for CSV generation.
 */
data class AmtccAttributeEntry(
    val slug: String,
    val name: String,
    val language: String,
    val value: String,
)

/**
 * One row of product-option classification data for AMTCC CSV generation.
 * Field order matches [AmtccFileSchema.ProductOptions.HEADER_ORDER].
 */
data class AmtccProductOptionRow(
    val taxonomyTypeName: String,
    val productToken: String,
    val brandToken: String,
    val productOptionToken: String,
    val productOptionName: String,
    val globalTradeItemNumber: String,
    val tariffCode: String,
    val sku: String,
    val productName: String,
    val productDescription: String,
    val shortDescriptionEnglish: String,
    val attributes: List<AmtccAttributeEntry>,
) {
    /** Values in schema column order for CSV writing. */
    fun toCsvValues(): List<String> = buildList {
        add(taxonomyTypeName)
        add(productToken)
        add(brandToken)
        add(productOptionToken)
        add(productOptionName)
        add(globalTradeItemNumber)
        add(tariffCode)
        add(sku)
        add(productName)
        add(productDescription)
        add(shortDescriptionEnglish)
        for (i in 0 until MAX_ATTRIBUTE_SLOTS) {
            val attr = attributes.getOrNull(i)
            add(attr?.slug.orEmpty())
            add(attr?.name.orEmpty())
            add(attr?.language.orEmpty())
            add(attr?.value.orEmpty())
        }
    }
}
