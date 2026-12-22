package com.faire.catalogs.bulk_products.images

private const val MIN_OPTION_VALUE_LENGTH = 2

/**
 * The options of one product, each named by its row, as a photo's name can point at them: by an option SKU, by an
 * option value, or by the full option key, the row's values in option order, as in `red s` for Red and S. Brands that
 * shoot each colour or size name the photo that way, so a photo matched through them is also the image of those
 * options.
 *
 * A digits-only value or one under [MIN_OPTION_VALUE_LENGTH] characters is never an option value, because brands
 * number a product's photos the same way: `AB1234_2.jpg` is the product's second photo, not the photo of size 2.
 */
internal class ProductOptions(rows: List<PhotoSheetRow>) {
    private val rowsBySku = rowsByKey(rows) { row -> row.sku?.let(PhotoNameNormalizer::normalize) }
    private val rowsByValueOfDimension = (0 until (rows.maxOfOrNull { it.optionValues.size } ?: 0)).map { dimension ->
        rowsByKey(rows) { row -> row.optionValues.getOrNull(dimension)?.let(::optionValue) }
    }
    private val rowsByFullKey = rowsByKey(rows, ::fullKeyOf)

    fun rowsWithSku(sku: String): Set<Int> = rowsBySku[sku].orEmpty()

    /**
     * The rows [text] names as a value of exactly one option dimension or as a full option key, or null when it names
     * no option. A value two dimensions share, such as `natural` for a colour and a finish, still points at the product
     * but at none of its options, so it gives an empty set.
     */
    fun rowsNamedBy(text: String): Set<Int>? {
        val dimensionsWithValue = rowsByValueOfDimension.mapNotNull { it[text] }
        return when {
            dimensionsWithValue.size == 1 -> dimensionsWithValue.single()
            text in rowsByFullKey -> rowsByFullKey.getValue(text)
            dimensionsWithValue.isEmpty() -> null
            else -> setOf()
        }
    }

    private fun optionValue(value: String): String? = PhotoNameNormalizer.normalize(value)?.takeIf(::isOptionValue)

    /** A key needs two or more values, since a single value is already read as a value of its dimension. */
    private fun fullKeyOf(row: PhotoSheetRow): String? {
        val values = row.optionValues.mapNotNull { value -> value?.let(PhotoNameNormalizer::normalize) }
        if (values.size < 2) return null

        return PhotoNameNormalizer.joinTokens(values).takeIf(::isOptionValue)
    }

    private fun isOptionValue(normalized: String): Boolean {
        return normalized.length >= MIN_OPTION_VALUE_LENGTH && !PhotoNameNormalizer.isDigitsOnly(normalized)
    }

    private fun rowsByKey(rows: List<PhotoSheetRow>, keyOf: (PhotoSheetRow) -> String?): Map<String, Set<Int>> {
        val rowsByKey = mutableMapOf<String, MutableSet<Int>>()
        for (row in rows) {
            val key = keyOf(row) ?: continue
            rowsByKey.getOrPut(key) { linkedSetOf() } += row.rowNumber
        }
        return rowsByKey
    }
}
