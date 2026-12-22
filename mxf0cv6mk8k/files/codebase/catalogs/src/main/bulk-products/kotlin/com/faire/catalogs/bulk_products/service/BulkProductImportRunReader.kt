package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.proto.bulk_products.GetImportRunsByTokensResponse
import com.faire.catalogs.proto.bulk_products.ImportRunLogSummary
import com.faire.catalogs.proto.bulk_products.ImportRunLogSummaryRow
import com.faire.catalogs.proto.bulk_products.ImportRunOverviewSummary
import com.faire.catalogs.proto.bulk_products.ImportRunSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RUNS_PER_QUERY_BATCH = 20

@Singleton
internal class BulkProductImportRunReader @Inject constructor(
    private val transactor: Transactor,
) {
    fun getImportRunsByTokens(
        runTokens: Set<Token<BULK_PRODUCT_IMPORT_RUN>>,
        includeOverview: Boolean,
        includeLogSummary: Boolean,
    ): GetImportRunsByTokensResponse {
        if (runTokens.isEmpty()) return GetImportRunsByTokensResponse()

        return transactor.callReplicaReadOnly { session ->
            val summaries = mutableListOf<ImportRunSummary>()
            val logSummaries = mutableListOf<ImportRunLogSummary>()
            for (batch in runTokens.chunked(RUNS_PER_QUERY_BATCH)) {
                val runs = CatalogsBulkProductImportRunQueries.findByTokens(session, batch)
                if (runs.isEmpty()) continue

                val overviews = if (includeOverview) {
                    CatalogsBulkProductImportRunQueries.findBulkOverviewCountsForImportRuns(session, runs)
                        .associate { overview ->
                            overview.bulkProductImportRun.token to ImportRunOverviewSummary(
                                fileIsInvalid = overview.fileIsInvalid,
                                productsWithErrorsCount = overview.productsWithErrorsCount,
                                productsCreatedCount = overview.productsCreatedCount,
                                productsUpdatedCount = overview.productsUpdatedCount,
                            )
                        }
                } else {
                    mapOf()
                }

                runs.mapTo(summaries) { run ->
                    ImportRunSummary(
                        token = run.token.id,
                        brandToken = run.brandToken.id,
                        type = run.type,
                        mode = run.mode,
                        status = run.status,
                        linesheetType = run.linesheetType,
                        createdAt = run.createdAt.millis,
                        productsToProcessCount = run.productsToProcessCount,
                        batchOperationToken = run.batchOperationToken?.id,
                        brandCatalogUpdateRequisitionToken = run.brandCatalogUpdateRequisitionToken?.id,
                        overview = overviews[run.token],
                        resolvedMode = run.resolvedMode,
                    )
                }

                if (includeLogSummary) {
                    val rows = CatalogsBulkProductImportRunLogQueries.findLogSummaryRows(session, runs.map { it.token })
                    rows.groupBy { it.runToken }.mapTo(logSummaries) { (runToken, runRows) ->
                        ImportRunLogSummary(
                            runToken = runToken.id,
                            rows = runRows.map { row ->
                                ImportRunLogSummaryRow(
                                    status = row.status,
                                    errorColumnIdentifier = row.errorColumnIdentifier,
                                    englishStatusMessage = row.englishStatusMessage,
                                    distinctRowKeys = row.distinctRowKeys,
                                )
                            },
                        )
                    }
                }
            }
            GetImportRunsByTokensResponse(runs = summaries, logSummaries = logSummaries)
        }
    }

    fun existsImportRunForBrandAndLinesheetType(brandToken: Token<BRAND>, linesheetType: LinesheetConfigType): Boolean {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductImportRunQueries.existsByBrandTokenAndLinesheetType(session, brandToken, linesheetType)
        }
    }
}
