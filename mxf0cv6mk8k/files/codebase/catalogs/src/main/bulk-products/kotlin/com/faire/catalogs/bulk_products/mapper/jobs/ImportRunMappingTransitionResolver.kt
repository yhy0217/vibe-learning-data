package com.faire.catalogs.bulk_products.mapper.jobs

import com.faire.proto.data.BulkProductImportRun

internal enum class ImportRunMappingTransition {
    RETRY_MAPPING,
    START_MAPPING,
    REJECT,
}

internal object ImportRunMappingTransitionResolver {
    fun resolve(status: BulkProductImportRun.ImportStatus): ImportRunMappingTransition {
        return when (status) {
            BulkProductImportRun.ImportStatus.MAPPING -> ImportRunMappingTransition.RETRY_MAPPING
            BulkProductImportRun.ImportStatus.PENDING -> ImportRunMappingTransition.START_MAPPING
            else -> ImportRunMappingTransition.REJECT
        }
    }
}
