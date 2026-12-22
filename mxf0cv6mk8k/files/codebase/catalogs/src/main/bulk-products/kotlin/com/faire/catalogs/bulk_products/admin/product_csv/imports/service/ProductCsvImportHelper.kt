package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.catalogs.bulk_products.common.service.FileNameGenerator
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvError
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.common.toToken
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.documents.InternalDocumentClient
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.admin.AdminComment
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvImportJobStatus
import com.faire.users.AdminUserCommentCreator
import com.faire.users.AdminUserCommentCreator.CommentCreator
import jakarta.inject.Inject

@TagProductArea(ProductArea.CSV_IMPORT)
internal class ProductCsvImportHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val productCsvErrorFactory: DbCatalogsProductCsvError.Factory,
    private val internalBulkImportExportEmailClient: InternalBulkImportExportEmailClient,
    private val clock: Clock,
    private val fileNameGenerator: FileNameGenerator,
    private val internalDocumentClient: InternalDocumentClient,
    private val adminUserCommentCreator: AdminUserCommentCreator,
) {

    fun saveFatalError(fileName: String, e: Exception) {
        transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, fileName)!!
            val error = ProductCsvError(
                type = ProductCsvError.Type.FATAL_EXCEPTION,
                description = "${e.javaClass.name} thrown with message ${e.message ?: "NULL"}. " +
                    "Op: ${LoggingMdc.operationId()}",
            )
            saveError(session, dbStatus, error)
        }
    }

    fun saveErrors(fileName: String, errors: List<ProductCsvError>) {
        if (errors.isEmpty()) return
        transactor.callPrimary { session ->
            for (error in errors) {
                val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, fileName)!!
                saveError(session, dbStatus, error)
            }
        }
    }

    private fun saveError(
        session: WriteSession,
        dbStatus: DbCatalogsProductCsvImportJobStatus,
        error: ProductCsvError,
    ) {
        productCsvErrorFactory.create(
            session,
            dbStatus,
            type = error.type!!,
            rowNumber = error.rowNumber,
            columnNumber = error.columnNumber,
            columnHeader = error.columnHeader,
            cellContents = error.cellContents,
            description = error.description!!,
        )
    }

    fun markJobAsFailedWithFormattingErrors(fileName: String) {
        transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, fileName)!!
            dbStatus.completedAt = clock.currentDateTime()
            dbStatus.resultType = ProductCsvImportJobStatus.ResultType.FAILED_VALIDATION
            session.update(dbStatus)
        }
    }

    fun markJobAsFailedWithFatalError(fileName: String) {
        transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, fileName)!!
            dbStatus.completedAt = clock.currentDateTime()
            dbStatus.resultType = ProductCsvImportJobStatus.ResultType.FAILED
            session.update(dbStatus)
        }
    }

    fun maybeCreateAdminCommentsAndSendEmail(fileName: String, brandToken: String, uploaderUserToken: String) {
        val jobStatus = fetchJobStatus(fileName) ?: return
        createAdminComment(fileName, brandToken, jobStatus)
        val errorReportFileName = writeErrorReportDocumentToS3(jobStatus)
        sendEmail(fileName, brandToken, uploaderUserToken, errorReportFileName, jobStatus)
    }

    private fun fetchJobStatus(fileName: String): ProductCsvImportJobStatus? {
        return transactor.callPrimaryReadOnly { session ->
            val dbJobStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, fileName)!!
            if (dbJobStatus.completedAt != null) {
                ProductCsvImportJobStatusWireConverter.toWire(session, dbJobStatus)
            } else {
                null
            }
        }
    }

    fun completeImportAndPerformSideEffects(
        fileName: String,
        brandToken: String,
        uploaderUserToken: String,
    ) {
        val (jobStatus, completed) = fetchAndMaybeCompleteJobStatus(fileName)

        if (jobStatus == null || jobStatus.completedAt == null) {
            return
        }

        if (completed) {
            createAdminComment(fileName, brandToken, jobStatus)
            val errorReportFileName = writeErrorReportDocumentToS3(jobStatus)
            sendEmail(fileName, brandToken, uploaderUserToken, errorReportFileName, jobStatus)
        }
    }

    private fun fetchAndMaybeCompleteJobStatus(fileName: String): Pair<ProductCsvImportJobStatus?, Boolean> {
        var completed = false
        val jobStatus = transactor.callPrimary { session ->
            val dbJobStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, fileName)
                ?: return@callPrimary null

            if (dbJobStatus.canBeCompleted()) {
                dbJobStatus.completedAt = clock.currentDateTime()
                dbJobStatus.resultType = ProductCsvImportJobStatus.ResultType.SUCCEEDED
                session.update(dbJobStatus)
                completed = true
            }

            ProductCsvImportJobStatusWireConverter.toWire(session, dbJobStatus)
        }

        return Pair(jobStatus, completed)
    }

    private fun createAdminComment(fileName: String, brandToken: String, status: ProductCsvImportJobStatus) {
        val uploadStatus = when (status.resultType) {
            ProductCsvImportJobStatus.ResultType.FAILED_VALIDATION -> "failed to validate"
            ProductCsvImportJobStatus.ResultType.SUCCEEDED ->
                if (status.failureCount == 0L) {
                    "succeeded with no errors"
                } else {
                    "succeeded with ${status.failureCount} errors"
                }
            ProductCsvImportJobStatus.ResultType.FAILED -> "failed"
            null -> "is in an unknown state"
        }

        adminUserCommentCreator.addComment(
            commentCreator = CommentCreator.RobotUser,
            brandToken = brandToken.toToken(),
            comment = "Bulk upload for $fileName $uploadStatus",
            reason = AdminComment.Reason.IMPORT_PRODUCT_CSV,
            actionDescription = "Bulk Upload Product CSV for Brand",
        )
    }

    private fun writeErrorReportDocumentToS3(status: ProductCsvImportJobStatus): String? {
        if (status.errors.isEmpty()) {
            return null
        }

        val text = ErrorReportWriter(status).write()
        val fileName = fileNameGenerator.withRandomSuffix(
            prefix = "uploadProductCsv-errorReport",
            suffix = ".txt",
        )
        internalDocumentClient.saveDocumentContentToS3(fileName, text)
        return fileName
    }

    private fun sendEmail(
        fileName: String,
        brandToken: String,
        uploaderUserToken: String,
        errorReportFileName: String?,
        status: ProductCsvImportJobStatus,
    ) {
        val resultType = status.resultType ?: return
        internalBulkImportExportEmailClient.sendUploadProductCsvReportEmail(
            csvFileName = fileName,
            errorReportFileName = errorReportFileName,
            brandToken = brandToken.toToken(),
            uploaderUserToken = uploaderUserToken.toToken(),
            resultType = resultType,
            successCount = status.successCount,
            failureCount = status.failureCount,
        )
    }
}
