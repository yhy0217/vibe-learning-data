package com.faire.catalogs.bulk_products

import com.faire.api.isGrpcInvalidArgument
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.client.CatalogsBulkProductImportRunReadClient
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeRequest
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensRequest
import com.faire.catalogs.proto.bulk_products.GrpcCatalogsBulkProductImportRunReadApiRPCServiceClient
import com.faire.catalogs.proto.bulk_products.ImportRunLogSummaryRow
import com.faire.catalogs.proto.bulk_products.ImportRunOverviewSummary
import com.faire.catalogs.proto.bulk_products.ImportRunSummary
import com.faire.catalogs.test.ForCatalogsTestRPCClients
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.WOO_COMMERCE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val LOG_EVENTS by ServiceEventFixture.eventIdentifier<String, BulkProductImportRunLogMigratingEvent>()
private val OVERVIEW_EVENTS by ServiceEventFixture.eventIdentifier<String, BulkProductImportRunOverviewMigratingEvent>()

private const val PRICE_COLUMN = "price"
private const val PRICE_REQUIRED = "Price is required"
private const val PRICE_INVALID = "Price is invalid"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CatalogsBulkProductImportRunReadRpcTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject private lateinit var serviceEventFixture: ServiceEventFixture
    @Inject private lateinit var localClient: CatalogsBulkProductImportRunReadClient
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var jettyService: JettyService

    @Inject
    @field:ForCatalogsTestRPCClients
    private lateinit var httpClientBuilder: OkHttpClient.Builder

    private val rpcClient by lazy {
        jettyService.awaitRunning()
        GrpcCatalogsBulkProductImportRunReadApiRPCServiceClient(
            GrpcClient.Builder()
                .client(httpClientBuilder.build())
                .baseUrl(jettyService.httpServerUrl)
                .build(),
        )
    }

    @Test
    fun `returns run overview and log groups with distinct row counts`() {
        val run = replicateRun()
        val overview = replicateOverview(run.token)
        replicateLog(run.token, "row-1")
        replicateLog(run.token, "row-2")
        replicateLog(run.token, "row-1", englishMessage = PRICE_INVALID)

        val response = rpcClient.GetImportRunsByTokens().executeBlocking(
            GetImportRunsByTokensRequest(
                runTokens = listOf(run.token.id),
                includeOverview = true,
                includeLogSummary = true,
            ),
        )

        assertThat(response.runs).containsExactly(
            ImportRunSummary(
                token = run.token.id,
                brandToken = run.brandToken.id,
                type = run.type,
                mode = run.mode,
                status = run.status,
                linesheetType = run.linesheetType,
                createdAt = run.createdAtMillis,
                productsToProcessCount = run.productsToProcessCount,
                batchOperationToken = run.batchOperationToken?.id,
                brandCatalogUpdateRequisitionToken = run.brandCatalogUpdateRequisitionToken?.id,
                overview = ImportRunOverviewSummary(
                    fileIsInvalid = overview.fileIsInvalid,
                    productsWithErrorsCount = overview.productsWithErrorsCount,
                    productsCreatedCount = overview.productsCreatedCount,
                    productsUpdatedCount = overview.productsUpdatedCount,
                ),
                resolvedMode = DRY_RUN,
            ),
        )
        with(response.logSummaries.single()) {
            assertThat(runToken).isEqualTo(run.token.id)
            assertThat(rows).containsExactlyInAnyOrder(logSummaryRow(PRICE_REQUIRED, 2), logSummaryRow(PRICE_INVALID, 1))
        }
    }

    @Test
    fun `resolves mode from import type without changing null raw mode`() {
        val validationRun = serviceEventFixture.createBulkProductImportRun(type = VALIDATION_ONLY, mode = null)
        val importRun = serviceEventFixture.createBulkProductImportRun(type = BULK_UPLOADER, mode = null)

        val response = rpcClient.GetImportRunsByTokens().executeBlocking(
            GetImportRunsByTokensRequest(runTokens = listOf(validationRun.token.id, importRun.token.id)),
        )

        assertThat(response.runs).allSatisfy { assertThat(it.mode).isNull() }
        assertThat(response.runs.associate { it.token to it.resolvedMode })
            .containsExactlyInAnyOrderEntriesOf(mapOf(validationRun.token.id to DRY_RUN, importRun.token.id to COMMIT))
    }

    @Test
    fun `ignores deleted overviews and logs and skips unknown tokens across batches`() {
        val run = replicateRun()
        replicateOverview(run.token, deleted = true)
        replicateLog(run.token, "row-1")
        replicateLog(run.token, "row-1")
        replicateLog(run.token, "row-2", deleted = true)
        val anotherRun = replicateRun()
        replicateLog(anotherRun.token, "row-1", englishMessage = PRICE_INVALID)
        val unknownTokens = List(25) { Token.generate<BULK_PRODUCT_IMPORT_RUN>().id }

        val response = rpcClient.GetImportRunsByTokens().executeBlocking(
            GetImportRunsByTokensRequest(
                runTokens = listOf(run.token.id) + unknownTokens + listOf(anotherRun.token.id, run.token.id),
                includeOverview = true,
                includeLogSummary = true,
            ),
        )

        assertThat(response.runs.map { it.token }).containsExactlyInAnyOrder(run.token.id, anotherRun.token.id)
        assertThat(response.runs.single { it.token == run.token.id }.overview).isNull()
        assertThat(response.logSummaries.associate { it.runToken to it.rows })
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    run.token.id to listOf(logSummaryRow(PRICE_REQUIRED, 1)),
                    anotherRun.token.id to listOf(logSummaryRow(PRICE_INVALID, 1)),
                ),
            )
    }

    @Test
    fun `omits overview and log summary unless requested`() {
        val run = replicateRun()
        replicateOverview(run.token)
        replicateLog(run.token, "row-1")

        val response = localClient.getImportRunsByTokens(GetImportRunsByTokensRequest(runTokens = listOf(run.token.id)))

        assertThat(response.runs.single().overview).isNull()
        assertThat(response.logSummaries).isEmpty()
    }

    @Test
    fun `rejects requests over the run token limit`() {
        val runTokens = List(101) { Token.generate<BULK_PRODUCT_IMPORT_RUN>().id }

        assertThatThrownBy {
            rpcClient.GetImportRunsByTokens().executeBlocking(GetImportRunsByTokensRequest(runTokens = runTokens))
        }.isGrpcInvalidArgument(
            "Validation failed: GetImportRunsByTokensRequest - runTokens: Field must be at most 100 characters",
        )
    }

    @Test
    fun `exists only for the matching brand and linesheet type`() {
        val run = replicateRun(linesheetType = WOO_COMMERCE_LINESHEET)

        assertThat(existsFor(run.brandToken, WOO_COMMERCE_LINESHEET)).isTrue()
        assertThat(existsFor(Token.generate(), WOO_COMMERCE_LINESHEET)).isFalse()
        assertThat(existsFor(run.brandToken, FAIRE_LINESHEET)).isFalse()
    }

    private fun existsFor(brandToken: Token<BRAND>, linesheetType: LinesheetConfigType): Boolean? {
        return rpcClient.ExistsImportRunForBrandAndLinesheetType().executeBlocking(
            ExistsImportRunForBrandAndLinesheetTypeRequest(brandToken = brandToken.id, linesheetType = linesheetType),
        ).exists
    }

    private fun replicateRun(linesheetType: LinesheetConfigType = FAIRE_LINESHEET): BulkProductImportRunMigratingEvent {
        return serviceEventFixture.createBulkProductImportRun(
            batchOperationToken = Token.generate(),
            status = COMPLETE,
            type = VALIDATION_ONLY,
            productsToProcessCount = 3,
            linesheetType = linesheetType,
            brandCatalogUpdateRequisitionToken = Token.generate(),
            createdAtMillis = clock.currentDateTime().withMillisOfSecond(0).millis,
        )
    }

    private fun replicateOverview(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        deleted: Boolean = false,
    ): BulkProductImportRunOverviewMigratingEvent {
        val id = Id.generate<DbCatalogsBulkProductImportRunOverview>().longValue().toString()
        val now = clock.currentTimeMillis()
        return serviceEventFixture.createEvent(OVERVIEW_EVENTS, id) {
            BulkProductImportRunOverviewMigratingEvent(
                id = id,
                bulkProductImportRunToken = runToken,
                productsCreatedCount = 2,
                productsDraftCreatedCount = 0,
                productsUpdatedCount = 3,
                productsUnchangedCount = 0,
                productsWithErrorsCount = 4,
                productsDeletedCount = 0,
                productsWithWarningsCount = 0,
                productsWithQualityIssuesCount = 0,
                fileIsInvalid = true,
                createdAtMillis = now,
                updatedAtMillis = now,
                deleted = deleted,
            )
        }
    }

    private fun replicateLog(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowKey: String,
        englishMessage: String = PRICE_REQUIRED,
        deleted: Boolean = false,
    ) {
        val id = Id.generate<DbCatalogsBulkProductImportRunLog>().longValue().toString()
        val now = clock.currentTimeMillis()
        serviceEventFixture.createEvent(LOG_EVENTS, id) {
            BulkProductImportRunLogMigratingEvent(
                id = id,
                token = Token.generate(),
                bulkProductImportRunToken = runToken,
                rootEntityToken = null,
                rootEntityAction = null,
                rowNumber = null,
                rowKey = rowKey,
                status = ERROR_INVALID_ROW,
                statusMessage = null,
                englishStatusMessage = englishMessage,
                errorColumnIdentifier = PRICE_COLUMN,
                createdAtMillis = now,
                updatedAtMillis = now,
                deleted = deleted,
            )
        }
    }

    private fun logSummaryRow(message: String, distinctRowKeys: Long): ImportRunLogSummaryRow {
        return ImportRunLogSummaryRow(
            status = ERROR_INVALID_ROW,
            errorColumnIdentifier = PRICE_COLUMN,
            englishStatusMessage = message,
            distinctRowKeys = distinctRowKeys,
        )
    }
}
