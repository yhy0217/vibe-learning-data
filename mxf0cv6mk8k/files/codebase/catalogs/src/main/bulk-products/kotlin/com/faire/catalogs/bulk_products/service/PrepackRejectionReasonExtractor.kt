package com.faire.catalogs.bulk_products.service

import com.faire.api.ApiException

private const val BAD_REQUEST_STATUS_CODE = 400

internal object PrepackRejectionReasonExtractor {
    fun extract(exception: ApiException): String? {
        val error = exception.error
        if (error.statusCode != BAD_REQUEST_STATUS_CODE) return null
        return (error.localizedMessage ?: error.message)?.takeIf { it.isNotBlank() }
    }
}
