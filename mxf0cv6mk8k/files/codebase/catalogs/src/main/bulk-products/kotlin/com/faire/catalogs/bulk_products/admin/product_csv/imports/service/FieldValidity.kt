package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

internal enum class FieldValidity {
    /**
     * A field which is only valid on a product row.
     */
    PRODUCT_ONLY,

    /**
     * A field which is only valid on an option row.
     */
    OPTION_ONLY,

    /**
     * A field which is valid on both product and option rows.
     */
    PRODUCT_AND_OPTION,

    /**
     * An option field which can be written on the product row as shorthand.
     *
     * I.e. if all 10 options have the same wholesale price, it can be written on the product row.
     */
    PRODUCT_SHORTHAND_OR_OPTION,
}
