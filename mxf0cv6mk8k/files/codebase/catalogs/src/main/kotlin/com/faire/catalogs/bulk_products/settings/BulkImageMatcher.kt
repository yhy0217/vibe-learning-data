package com.faire.catalogs.bulk_products.settings

/**
 * The automatic photo rules. When one product is a photo's only candidate, the first rule that matched it is the one
 * that assigns it, and the photo resolver evaluates them in this order: SKU, STYLE_CODE for a stem equal to a style
 * identifier or to a first part only one product has, IDENTIFIER_SUFFIX for the exact style followed by a colour or a
 * view word, then for an identifier followed by an option value, then for an identifier followed by any suffix,
 * NORMALISED_PRODUCT_NAME, STYLE_CODE for a style identifier with text run on without a separator, then
 * SKU for an option SKU with text run on the same way.
 */
enum class BulkImageMatcher {
    SKU,
    STYLE_CODE,
    IDENTIFIER_SUFFIX,
    NORMALISED_PRODUCT_NAME,
}
