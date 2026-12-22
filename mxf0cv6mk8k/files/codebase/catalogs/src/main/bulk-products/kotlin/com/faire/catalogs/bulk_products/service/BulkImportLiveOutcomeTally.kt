package com.faire.catalogs.bulk_products.service

import com.faire.api.common.isTokenOf
import com.faire.catalogs.bulk_products.persistence.queries.CreatedProductOutcomeLogQueries.CreatedProductOutcomeLog
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.BulkProductImportIssue.Code
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.REQUESTED
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.SYSTEM
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.BulkProductImportRunOverview.LiveOutcomeCounts
import com.faire.proto.data.Product.LifecycleState

private val NON_BLOCKING_ISSUE_CODES = setOf(
    Code.CODE_UNKNOWN,
    Code.FILE_UNREADABLE,
    Code.FILE_TEMPLATE_INVALID,
    Code.FILE_UNKNOWN_COLUMN,
    Code.FILE_NO_VALID_ROWS,
    Code.FILE_TRUNCATED,
    Code.NOTE_SELLING_METHOD_CONVERTED,
    Code.NOTE_INVENTORY_STALE,
    Code.NOTE_TRANSLATION_IGNORED,
    Code.NOTE_DESCRIPTION_UNIFIED,
    Code.NOTE_CUSTOMIZATION_NATIVE_APP_UNSUPPORTED,
)

internal class BulkImportLiveOutcomeTally {
    private val draftOriginsByProductToken = mutableMapOf<String, MutableSet<DraftOrigin>>()
    private val rowNumbersByProductToken = mutableMapOf<String, MutableList<Int>>()
    private val blockingRowNumbers = mutableSetOf<Int>()
    private val createdAsDraftProductTokens = mutableSetOf<String>()

    val productTokens: Set<String>
        get() = rowNumbersByProductToken.keys

    fun add(logs: List<CreatedProductOutcomeLog>) {
        for (log in logs) {
            val rowNumber = log.rowNumber ?: continue
            when (log.status) {
                ROW_WARNING -> {
                    if (isBlocking(log.errorCode)) {
                        blockingRowNumbers.add(rowNumber)
                    }
                }
                ROW_SUCCESS -> {
                    val productToken = productTokenOf(log) ?: continue
                    rowNumbersByProductToken.getOrPut(productToken) { mutableListOf() }.add(rowNumber)
                    if (log.rootEntityAction == ENTITY_CREATED_DRAFT) {
                        createdAsDraftProductTokens.add(productToken)
                    }
                    val draftOrigins = draftOriginsByProductToken.getOrPut(productToken) { mutableSetOf() }
                    val draftOrigin = log.draftOrigin
                    if (draftOrigin != null) {
                        draftOrigins.add(draftOrigin)
                    }
                }
                else -> Unit
            }
        }
    }

    fun classify(lifecycleStateByProductToken: Map<String, LifecycleState>): BulkImportLiveOutcomes {
        val productsInRowOrder = rowNumbersByProductToken.entries.sortedBy { (_, rowNumbers) -> rowNumbers.min() }
        val outcomeByProductToken = productsInRowOrder.mapNotNull { (productToken, rowNumbers) ->
            val lifecycleState = lifecycleStateByProductToken[productToken] ?: lifecycleStateFromLog(productToken)
            outcomeOf(productToken, rowNumbers, lifecycleState)?.let { productToken to it }
        }.toMap()
        return BulkImportLiveOutcomes(outcomeByProductToken)
    }

    private fun lifecycleStateFromLog(productToken: String): LifecycleState =
        if (productToken in createdAsDraftProductTokens) LifecycleState.DRAFT else LifecycleState.PUBLISHED

    private fun outcomeOf(
        productToken: String,
        rowNumbers: List<Int>,
        lifecycleState: LifecycleState,
    ): BulkImportLiveOutcome? {
        return when (lifecycleState) {
            LifecycleState.PUBLISHED -> BulkImportLiveOutcome.PUBLISHED
            LifecycleState.DRAFT -> {
                val draftOrigins = draftOriginsByProductToken[productToken].orEmpty()
                val hasBlockingIssues = rowNumbers.any { it in blockingRowNumbers }
                when {
                    SYSTEM in draftOrigins -> BulkImportLiveOutcome.MISSING_FIELDS
                    REQUESTED in draftOrigins && hasBlockingIssues -> BulkImportLiveOutcome.MISSING_FIELDS
                    REQUESTED in draftOrigins -> BulkImportLiveOutcome.READY_TO_PUBLISH
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun productTokenOf(log: CreatedProductOutcomeLog): String? =
        log.rootEntityToken?.takeIf { it.isTokenOf(PRODUCT) } ?: log.rowKey?.takeIf { it.isTokenOf(PRODUCT) }

    private fun isBlocking(code: Code?): Boolean = code != null && code !in NON_BLOCKING_ISSUE_CODES
}

internal enum class BulkImportLiveOutcome {
    READY_TO_PUBLISH,
    MISSING_FIELDS,
    PUBLISHED,
}

internal class BulkImportLiveOutcomes(
    private val outcomeByProductToken: Map<String, BulkImportLiveOutcome>,
) {
    fun toCounts(): LiveOutcomeCounts = LiveOutcomeCounts(
        readyToPublishCount = countOf(BulkImportLiveOutcome.READY_TO_PUBLISH),
        missingFieldsCount = countOf(BulkImportLiveOutcome.MISSING_FIELDS),
        publishedCount = countOf(BulkImportLiveOutcome.PUBLISHED),
    )

    fun productTokensInRowOrder(outcome: BulkImportLiveOutcome): List<String> =
        outcomeByProductToken.filterValues { it == outcome }.keys.toList()

    private fun countOf(outcome: BulkImportLiveOutcome): Long =
        outcomeByProductToken.values.count { it == outcome }.toLong()
}
