package com.faire.catalogs.bulk_products.service

/**
 * The value for status could be:
 * Backordered / Out of Stock / Inactive: in attribute editor and when exporting.
 * Active: in attribute editor, old import, and when exporting
 * Draft: in import, edit, and when exporting
 * Published: in import and edit
 * Unpublished / Deleted: in edit
 */
internal data class ProductOrOptionStatuses(
    val publishedStatusString: String,
    val unpublishedStatusString: String,
    val deletedStatusString: String,
    val draftStatusString: String,
    val activeStatusString: String,
    val inactiveStatusString: String,
    val backorderedStatusString: String,
    val outOfStockStatusString: String,
)
