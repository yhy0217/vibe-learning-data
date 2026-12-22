package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.AGENT
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.BRAND
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.ONBOARDING
import com.faire.catalogs.bulk_products.metrics.BulkProductImportPassMetric.Caller.WORKATO
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY

internal object BulkProductImportPassCaller {
    fun resolve(
        importType: ImportType,
        userToken: Token<USER>?,
        robotUserToken: Token<USER>,
        isEmployee: Boolean?,
    ): Caller {
        if (importType == VALIDATION_ONLY) {
            return ONBOARDING
        }
        if (userToken == robotUserToken && importType == BULK_UPLOADER) {
            return WORKATO
        }
        if (userToken == null || isEmployee == null) {
            return AGENT
        }
        if (isEmployee) {
            return AGENT
        }
        return BRAND
    }
}
