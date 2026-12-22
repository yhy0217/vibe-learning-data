package com.faire.catalogs.bulk_products.images

private val PLACEHOLDERS = setOf(
    "-",
    "n/a",
    "none",
    "#n/a",
    "#value!",
    "#ref!",
    "#name?",
    "#div/0!",
    "#null!",
    "#num!",
)
private val BOOLEAN_PLACEHOLDERS = setOf("0", "1")

/**
 * Spreadsheet values that brands put in an image cell to mean "no image", shared by the parser and the run resolver
 * so a placeholder is dropped the same way whether it fills a cell or sits between file names. A bare `0` or `1` is a
 * file name only when a file with that name was uploaded.
 */
internal object ImageCellPlaceholders {
    fun isPlaceholder(token: String, isUploadedFileName: (String) -> Boolean): Boolean {
        return token.isEmpty() ||
            token.lowercase() in PLACEHOLDERS ||
            (token in BOOLEAN_PLACEHOLDERS && !isUploadedFileName(token))
    }
}
