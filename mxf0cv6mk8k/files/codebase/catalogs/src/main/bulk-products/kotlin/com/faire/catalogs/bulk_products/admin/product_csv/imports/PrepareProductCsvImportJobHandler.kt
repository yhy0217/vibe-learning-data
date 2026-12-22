package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.ImportProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.PrepareProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportHelper
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvRowGroupPreparer
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowGroup
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.common.Token
import com.faire.common.toList
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCsvError
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import com.opencsv.CSVReader
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CSV_IMPORT)

@Singleton
@TagProductArea(ProductArea.CSV_IMPORT)
internal class PrepareProductCsvImportJobHandler @Inject constructor(
    private val handlerFactory: InternalPrepareProductCsvImportJobHandler.Factory,
) : JobHandler<PrepareProductCsvImportJob> {
    override fun handle(job: PrepareProductCsvImportJob): JobRun {
        return handlerFactory.create(job).handle()
    }
}

@TagProductArea(ProductArea.CSV_IMPORT)
internal class InternalPrepareProductCsvImportJobHandler @AssistedInject internal constructor(
    private val s3Client: S3Client,
    private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val productCsvImportHelper: ProductCsvImportHelper,
    private val dbProductCsvJobFactory: DbCatalogsProductCsvImportJob.Factory,
    @Assisted private val job: PrepareProductCsvImportJob,
) {
    fun handle(): JobRun {
        markJobAsStarted()
        val uploadFailed = importCsv()
        if (uploadFailed) {
            productCsvImportHelper.maybeCreateAdminCommentsAndSendEmail(job.fileName, job.brandToken, job.uploaderUserToken)
        }
        return JobRun.done()
    }

    private fun importCsv(): Boolean {
        var uploadFailed = false

        try {
            when (val results = prepareRowGroups()) {
                is CsvResult.Failure -> {
                    productCsvImportHelper.saveErrors(job.fileName, results.error)
                    productCsvImportHelper.markJobAsFailedWithFormattingErrors(job.fileName)
                    uploadFailed = true
                }
                is CsvResult.Success -> createRowGroupProductImportJobs(results.value)
            }
        } catch (e: Exception) {
            logger.error(e, "Exception encountered in Csv Importer")
            productCsvImportHelper.saveFatalError(job.fileName, e)
            productCsvImportHelper.markJobAsFailedWithFatalError(job.fileName)
            uploadFailed = true
        }

        return uploadFailed
    }

    private fun createRowGroupProductImportJobs(groups: List<ProductRowGroup>) {
        val groupsAndDbJobIds = transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, job.fileName)!!

            groups.associateWith { dbProductCsvJobFactory.create(session, Token.generate(), dbStatus) }
                .mapValues { it.value.id }
        }

        val totalGroups = groups.size.toLong()
        jobPublisher.publishInBatch(
            groupsAndDbJobIds.map { job.toImportProductCsvImportJob(totalGroups, it.key, it.value) },
        )
    }

    private fun prepareRowGroups(): CsvResult<List<ProductRowGroup>, List<ProductCsvError>> {
        val prepared = ProductCsvRowGroupPreparer.prepare(readNonBlankLinesFromCsv())
        productCsvImportHelper.saveErrors(job.fileName, prepared.unmappedColumnErrors)
        return prepared.rowGroups
    }

    private fun readNonBlankLinesFromCsv(): List<Row> {
        return s3Client.getDocument(job.fileName) { inputStream ->
            val csvReader = CSVReader(inputStream.bufferedReader())

            csvReader.use {
                NonEmptyRowSequence(csvReader.iterator()).toList()
            }
        } ?: listOf()
    }

    private fun markJobAsStarted() {
        transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, job.fileName)!!
            dbStatus.startedAt = clock.currentDateTime()
            session.update(dbStatus)
        }
    }

    interface Factory {
        fun create(job: PrepareProductCsvImportJob): InternalPrepareProductCsvImportJobHandler
    }
}

private fun PrepareProductCsvImportJob.toImportProductCsvImportJob(
    totalGroups: Long,
    group: ProductRowGroup,
    jobId: Id<DbCatalogsProductCsvImportJob>,
): ImportProductCsvImportJob {
    val rows = listOf(group.productRow) + group.optionRows
    return ImportProductCsvImportJob(
        jobId = jobId,
        brandToken = brandToken,
        fileName = fileName,
        uploaderUserToken = uploaderUserToken,
        submittedByUserToken = submittedByUserToken,
        totalGroups = totalGroups,
        rows = rows.map { it as ParsedRow<ProductRowParseData> },
    )
}
