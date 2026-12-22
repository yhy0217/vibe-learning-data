package com.faire.catalogs.bulk_products.jobs

import org.joda.time.DateTime

internal data class ItemState(
    val completedAt: DateTime?,
    val errorMessage: String?,
    val documentId: String,
)
