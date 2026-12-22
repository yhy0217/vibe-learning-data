package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.api.isBadRequest
import com.faire.brand.createBrand
import com.faire.brand.createUser
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.PriceColumnWriterFactory
import com.faire.catalogs.bulk_products.admin.product_csv.service.RealProductCsvService
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.catalogs.bulk_products.service.BulkExportInventoryReader
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.common.Token
import com.faire.core.cache.WireCache
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.csv.CsvKey
import com.faire.documents.InternalDocumentClient
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val DOCUMENTS_BUCKET_NAME = "test-documents-bucket"
private const val CSV_FILE_NAME = "createProductsFromUploadedCsv-NotRandom.csv"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealProductCsvServiceImportComponentTest {
    @MiskTestModule
    private val module = ProductCsvImportHelperTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobFactory: DbCatalogsProductCsvImportJob.Factory

    @Inject
    private lateinit var statusFactory: DbCatalogsProductCsvImportJobStatus.Factory

    private val s3Client: S3Client = mockk()
    private val sessionDataProvider: SessionDataProvider = mockk()
    private val jobPublisher: JobPublisher = mockk(relaxed = true)
    private val wireCache: WireCache = mockk(relaxed = true)
    private val internalDocumentClient: InternalDocumentClient = mockk(relaxed = true)
    private val settings: Settings = mockk(relaxed = true)
    private val priceColumnWriterFactory: PriceColumnWriterFactory = mockk(relaxed = true)
    private val bulkExportInventoryReader: BulkExportInventoryReader = mockk(relaxed = true)

    private val service by lazy {
        every { s3Client.exists(DOCUMENTS_BUCKET_NAME, CSV_FILE_NAME) } returns true
        every { sessionDataProvider.get() } returns null
        RealProductCsvService(
            s3Client = s3Client,
            clock = clock,
            jobPublisher = jobPublisher,
            transactor = transactor,
            sessionDataProvider = sessionDataProvider,
            wireCache = wireCache,
            dbProductCsvImportJobStatusFactory = statusFactory,
            internalDocumentClient = internalDocumentClient,
            settings = settings,
            priceColumnWriterFactory = priceColumnWriterFactory,
            productOptionSorter = ProductOptionSorter(),
            bulkExportInventoryReader = bulkExportInventoryReader,
            documentsBucketName = DOCUMENTS_BUCKET_NAME,
        )
    }

    @Test
    fun `counts the jobs of an import by state when reporting its status`() {
        val brandToken = serviceEventFixture.createBrand().token
        val uploaderUserToken = serviceEventFixture.createUser().token
        service.createProductsFromUploadedCsv(uploaderUserToken, brandToken, CsvKey.FileName(CSV_FILE_NAME))
        seedImportJobs(DbCatalogsProductCsvImportJob.State.COMPLETED, DbCatalogsProductCsvImportJob.State.FAILED)

        val status = service.getImportStatus(CsvKey.FileName(CSV_FILE_NAME))

        assertThat(status.successCount).isEqualTo(1)
        assertThat(status.failureCount).isEqualTo(1)
    }

    @Test
    fun `errors if you submit the same csv file twice`() {
        val brandToken = serviceEventFixture.createBrand().token
        val uploaderUserToken = serviceEventFixture.createUser().token
        val csvKey = CsvKey.FileName(CSV_FILE_NAME)
        service.createProductsFromUploadedCsv(uploaderUserToken, brandToken, csvKey)

        assertThatThrownBy {
            service.createProductsFromUploadedCsv(uploaderUserToken, brandToken, csvKey)
        }.isBadRequest("This CSV has already been imported $CSV_FILE_NAME")
    }

    private fun seedImportJobs(vararg jobStates: DbCatalogsProductCsvImportJob.State) {
        transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, CSV_FILE_NAME)!!
            for (jobState in jobStates) {
                val dbJob = jobFactory.create(session, Token.generate(), dbStatus)
                dbJob.state = jobState
                session.update(dbJob)
            }
        }
    }
}
