package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.BulkProductImportIssue

data class BulkImportError(
    val englishMessage: String,
    val localizedMessage: String,
    val key: String? = null,
    val code: BulkProductImportIssue.Code? = null,
    val columnIdentifier: String? = null,
)
