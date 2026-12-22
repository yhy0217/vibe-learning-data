package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.BulkUploadDocumentClassification

private const val FAIRE_LIKE_SUBSTRING = "FAIRE_"
private val FAIRE_LIKE_ENTRIES =
    BulkUploadDocumentClassification.entries.filter { it.name.contains(FAIRE_LIKE_SUBSTRING) }

internal fun BulkUploadDocumentClassification.isFaireLike(): Boolean = this in FAIRE_LIKE_ENTRIES
