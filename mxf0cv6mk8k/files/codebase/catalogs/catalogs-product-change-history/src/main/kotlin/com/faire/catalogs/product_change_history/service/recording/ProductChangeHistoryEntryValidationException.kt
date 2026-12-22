package com.faire.catalogs.product_change_history.service.recording

internal class ProductChangeHistoryEntryValidationException(
    message: String,
    val errors: List<String>,
) : IllegalArgumentException(message)
