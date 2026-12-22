package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvImportJob
import com.faire.proto.data.ProductCsvImportJobStatus

internal object ProductCsvImportJobStatusWireConverter {
    fun toWire(session: ReadSession, dbStatus: DbCatalogsProductCsvImportJobStatus): ProductCsvImportJobStatus {
        val wiredSuccessCount = if (dbStatus.jobs.isEmpty()) {
            dbStatus.successCount
        } else {
            dbStatus.jobs.count { it.state == DbCatalogsProductCsvImportJob.State.COMPLETED }.toLong()
        }
        val wiredFailureCount = if (dbStatus.jobs.isEmpty()) {
            dbStatus.failureCount
        } else {
            dbStatus.jobs.count { it.state == DbCatalogsProductCsvImportJob.State.FAILED }.toLong()
        }

        return ProductCsvImportJobStatus(
            job = ProductCsvImportJob(
                brandToken = CatalogsProductCsvQueries.findBrandTokenById(session, dbStatus.brandId).id,
                fileName = dbStatus.fileName,
                userToken = CatalogsProductCsvQueries.findUserTokenById(session, dbStatus.userId).id,
            ),
            startedAt = dbStatus.startedAt?.millis,
            completedAt = dbStatus.completedAt?.millis,
            resultType = dbStatus.resultType,
            successCount = wiredSuccessCount,
            failureCount = wiredFailureCount,
            errors = dbStatus.errors.map { dbError ->
                ProductCsvError(
                    type = dbError.type,
                    description = dbError.description,
                    rowNumber = dbError.rowNumber,
                    columnNumber = dbError.columnNumber,
                    cellContents = dbError.cellContents,
                    columnHeader = dbError.columnHeader,
                )
            },
        )
    }
}
