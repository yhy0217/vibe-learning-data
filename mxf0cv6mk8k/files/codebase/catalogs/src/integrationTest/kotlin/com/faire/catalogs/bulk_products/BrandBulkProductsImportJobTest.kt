package com.faire.catalogs.bulk_products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.PRODUCT_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.NUM_HEADERS
import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.external.BatchOperationQueries
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.BatchOperationUpdated
import com.faire.proto.data.BatchOperationUpdated.State.COMPLETED
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_TOO_LONG
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.websockets.NexusWebSocketDispatchRequest.WebSocketApplication
import com.faire.proto.websockets.WebSocketMessage
import com.faire.proto.websockets.WebSocketMessage.Type.BATCH_OPERATION_UPDATED
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.faire.webserver.websocket.TestConnectedClientsRouter
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsImportJobTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var connectedClientsRouter: TestConnectedClientsRouter

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var brandBulkProductService: BrandBulkProductService

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName("Blanket")
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
        brand = brandUser.brand
    }

    @Test
    fun `state transitions`() {
        val spreadsheet = testBulkProductSheetCreator.withBrandScope(brand.token) {
            testBulkProductSheetCreator.getProductSheetBytes(
                listOf(mapOf(PRODUCT_NAME to "Thor Cape", STATUS_V2 to "Draft", PRODUCT_TYPE to "Blanket")),
            )
        }
        val runToken = testBulkProductSheetCreator.createImportRun(brandUser, spreadsheet)
        assertThat(getRunDetails(runToken).run!!.status).isEqualTo(PENDING)

        val submittedRun = brandUser.action<BrandBulkProductImportRunsAction>().submitBulkImportRun(
            requestBrandToken = brandUser.brandToken,
            bulkProductImportRunTokenString = runToken.id,
            mode = null,
        ).runDetails!!.run!!
        assertThat(submittedRun.status).isEqualTo(SUBMITTED)

        val batchToken = getBatchOperationToken(runToken)

        assertThat(jobPublisher.publishedJobsCount<BrandBulkProductsImportJob>()).isEqualTo(1)
        assertThat(connectedClientsRouter.takeBatchOperationMessage()).isNull()

        jobPublisher.runJobs(true)
        repeat(2) {
            jobPublisher.publish(
                BrandBulkProductsImportJob(
                    batchOperationToken = batchToken,
                    localeKey = LocaleKey.ENGLISH,
                    brandToken = brand.token,
                    productCreationSource = null,
                ),
            )
        }
        assertThat(getRunDetails(runToken).run!!.status).isEqualTo(COMPLETE)

        val message = checkNotNull(connectedClientsRouter.takeBatchOperationMessage())
        assertThat(message.batchOperationUpdated).isEqualTo(BatchOperationUpdated(batchToken.id, COMPLETED))
        assertThat(connectedClientsRouter.takeBatchOperationMessage()).isNull()
    }

    @Test
    @RunJobs
    fun `blank rows are accounted for when reporting row numbers`() {
        val productValues = mapOf(PRODUCT_NAME to "Thor Cape", STATUS_V2 to "Draft", PRODUCT_TYPE to "Blanket")
        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(
            brandUser = brandUser,
            productSheetValues = listOf(productValues, mapOf(), productValues + (PRODUCT_NAME to "Loki Cape")),
        )

        assertThat(testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken).map { it.rowNumber }.distinct()).containsExactly(4, 6)
    }

    @Test
    fun `import completes without errors even if productsToProcessCount is missing`() {
        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(
            brandUser = brandUser,
            productSheetValues = listOf(
                mapOf(PRODUCT_NAME to "Thor Cape", STATUS_V2 to "Draft", PRODUCT_TYPE to "Blanket"),
            ),
        )

        jobPublisher.processJobsOfType<BrandBulkProductsImportJob>()
        jobPublisher.processJobsOfType<BrandBulkProductsChunkImportJob>()

        transactor.callPrimary { session ->
            val dbImportRun = CatalogsBulkProductImportRunQueries.findByToken(session, runToken)
            dbImportRun.productsToProcessCount = null
            session.save(dbImportRun)
        }

        jobPublisher.processJobsOfType<ExpressQueueProductGroupImportJob>()

        assertThat(getRunDetails(runToken).run!!.status).isEqualTo(COMPLETE)
    }

    @Test
    @RunJobs
    fun `batch operation items can be created even if product name or token is too long`() {
        val productValues = mapOf(
            PRODUCT_NAME to "n".repeat(PRODUCT_NAME_MAX_LENGTH + 1),
            PRODUCT_TOKEN to "p".repeat(150),
            PRODUCT_TYPE to "Blanket",
            STATUS_V2 to "Published",
        )

        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(brandUser, listOf(productValues))

        assertThat(jobPublisher.publishedJobsCount<ExpressQueueProductGroupImportJob>()).isEqualTo(1)
        assertThat(jobPublisher.publishedJobsCount<ProductGroupImportJob>()).isEqualTo(0)
        val batchOperationToken = getBatchOperationToken(runToken)
        transactor.callReplicaReadOnly { session ->
            assertThat(BatchOperationQueries.findByToken(session, batchOperationToken).items).hasSize(1)
        }

        assertThat(getRunDetails(runToken).runOverview!!.productsWithErrorsCount).isEqualTo(1L)
        val productNameMessage = "The text in Product Name is too long. Shorten it to $PRODUCT_NAME_MAX_LENGTH characters or fewer."
        val productTokenMessage = "The text in Product Token is too long. Shorten it to 12 characters or fewer."
        assertThat(testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken)).containsExactlyInAnyOrder(
            cellTooLongLog(runToken, productNameMessage, PRODUCT_NAME.name),
            cellTooLongLog(runToken, productTokenMessage, PRODUCT_TOKEN.name),
        )
    }

    private fun cellTooLongLog(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        message: String,
        columnIdentifier: String,
    ): EntityLevelBulkProductImportRunLog {
        return EntityLevelBulkProductImportRunLog(
            runToken = runToken.id,
            rowNumber = NUM_HEADERS + 1,
            status = BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW,
            statusMessage = message,
            englishStatusMessage = message,
            issues = listOf(
                BulkProductImportIssue(
                    code = CELL_TOO_LONG,
                    message = message,
                    englishMessage = message,
                    columnIdentifier = columnIdentifier,
                ),
            ),
        )
    }

    private fun getRunDetails(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): BulkProductImportRunDetails {
        return brandBulkProductService.getBulkProductImportRunDetails(brand.token, runToken)
    }

    private fun getBatchOperationToken(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Token<BATCH_OPERATION> {
        return transactor.callPrimary { session ->
            checkNotNull(CatalogsBulkProductImportRunQueries.getBatchOperationTokenWithImportRun(session, runToken))
        }
    }

    private fun TestConnectedClientsRouter.takeBatchOperationMessage(): WebSocketMessage? {
        return takeDispatchedMessageTo(
            app = WebSocketApplication.BATCH_OPERATION,
            userToken = brandUser.getOwnerToken().id,
            type = BATCH_OPERATION_UPDATED,
        )
    }
}
