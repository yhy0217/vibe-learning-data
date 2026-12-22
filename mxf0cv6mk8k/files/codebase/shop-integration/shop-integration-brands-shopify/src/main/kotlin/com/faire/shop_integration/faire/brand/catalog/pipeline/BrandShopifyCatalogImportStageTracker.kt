package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportOutcomeRecorder
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportQueries
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_FAILURE_MESSAGE_LENGTH = 1024

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandShopifyCatalogImportStageTracker @Inject constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val outcomeRecorder: BrandCatalogImportOutcomeRecorder,
) {
    fun load(
        session: ReadSession,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        expectedStage: BrandShopifyCatalogImportStage,
    ): StageLoadResult {
        val dbProgress = BrandShopifyCatalogImportProgressQueries.singleOrNullByImportToken(session, importToken)
            ?: return StageLoadResult.Stop("Import $importToken has no progress row.")
        val dbImport = BrandCatalogImportQueries.findByToken(session, brandLinkScoping.brandLinkId, importToken)

        return when {
            dbImport.state in BrandCatalogImportQueries.FINISHED_STATES ->
                StageLoadResult.Stop("Import $importToken is ${dbImport.state}.")
            dbProgress.status != BrandShopifyCatalogImportProgressStatus.RUNNING ->
                StageLoadResult.Stop("Import $importToken progress is ${dbProgress.status}.")
            dbProgress.currentStage != expectedStage ->
                StageLoadResult.Stop("Import $importToken is at stage ${dbProgress.currentStage}, not $expectedStage.")
            else -> StageLoadResult.Proceed(dbImport = dbImport, dbProgress = dbProgress)
        }
    }

    fun inStage(
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        stage: BrandShopifyCatalogImportStage,
        work: (WriteSession, StageLoadResult.Proceed) -> JobRun,
    ): JobRun {
        return transactor.callPrimary { session ->
            when (val loaded = load(session, importToken, stage)) {
                is StageLoadResult.Stop -> JobRun.skip(loaded.reason)
                is StageLoadResult.Proceed -> work(session, loaded)
            }
        }
    }

    fun markStageFailed(
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        stage: BrandShopifyCatalogImportStage,
        message: String,
    ) {
        val importId = transactor.callPrimaryReadOnly { session ->
            when (val result = load(session, importToken, stage)) {
                is StageLoadResult.Stop -> null
                is StageLoadResult.Proceed -> result.dbImport.id
            }
        } ?: return

        outcomeRecorder.markFailed(
            importId = importId,
            apiFailure = ApiFailure(reason = ApiFailureReason.INTERNAL_SERVER_ERROR, message = message),
            failurePoint = failurePointOf(stage),
        ) { session ->
            val dbProgress = BrandShopifyCatalogImportProgressQueries.singleOrNullByImportToken(session, importToken)
                ?: error("Import $importToken has no progress row.")
            dbProgress.status = BrandShopifyCatalogImportProgressStatus.FAILED
            dbProgress.lastFailureMessage = message.take(MAX_FAILURE_MESSAGE_LENGTH)
            session.update(dbProgress)
        }
    }

    private fun failurePointOf(stage: BrandShopifyCatalogImportStage): FailurePoint {
        return when (stage) {
            BrandShopifyCatalogImportStage.PULL_PRODUCTS -> FailurePoint.SHOPIFY_PULL
            BrandShopifyCatalogImportStage.LINK_BY_SKU,
            BrandShopifyCatalogImportStage.CHOOSE_ENTITY_RESOLUTION_OR_CREATION,
            BrandShopifyCatalogImportStage.ENTITY_RESOLUTION,
            BrandShopifyCatalogImportStage.CREATE_FAIRE_PRODUCTS,
            -> FailurePoint.FAIRE_PUSH
        }
    }

    sealed interface StageLoadResult {
        data class Stop(val reason: String) : StageLoadResult

        data class Proceed(
            val dbImport: DbBrandCatalogImport,
            val dbProgress: DbBrandShopifyCatalogImportProgress,
        ) : StageLoadResult
    }
}
