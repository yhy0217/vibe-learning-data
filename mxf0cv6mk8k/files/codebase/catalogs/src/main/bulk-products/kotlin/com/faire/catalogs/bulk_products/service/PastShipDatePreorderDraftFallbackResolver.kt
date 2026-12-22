package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PastShipDatePreorderDraftFallbackResolver @Inject constructor(
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
) {
    /**
     * Catalogs initially rejects a past ship date only when both the product and option are Published.
     * Drafting only the option is not durable, though: when a Published product has one available
     * option, Catalogs synchronizes that option back to Published before post-write validation. Draft
     * the product group so the fallback survives that lifecycle synchronization.
     *
     * When a row omits the status/optionStatus column (null), fall back to the *actual* current
     * lifecycle of the existing product/option rather than assuming Published -- an edit that never
     * touches those columns must not treat an already-Draft/Unpublished product or option as
     * Published just because this row didn't respecify it.
     */
    fun applyIfNeeded(productOrOptionDataRows: List<ProductOrOptionDataRow>, importLogger: ImportLogger) {
        val startOfToday = clock.currentDateTime().withTimeAtStartOfDay()
        val rowsNeedingFallback = productOrOptionDataRows.filter { row ->
            val data = row.productOrOptionData
            data.status != ProductOrOptionStatus.DELETED &&
                data.optionStatus != ProductOrOptionStatus.DELETED &&
                data.shipByStartDate?.withTimeAtStartOfDay()?.isBefore(startOfToday) == true &&
                shouldDetectPastShipDateIssue(data)
        }
        if (rowsNeedingFallback.isEmpty()) return

        val shouldConvertPublished = rowsNeedingFallback.any { row -> bothPublished(row.productOrOptionData) }
        if (shouldConvertPublished) {
            for (row in productOrOptionDataRows) {
                val data = row.productOrOptionData
                if (data.status != ProductOrOptionStatus.DELETED) {
                    data.status = ProductOrOptionStatus.DRAFT
                }
            }
        }
        val warning = BulkImportDraftIssueNotes.pastShipDateWarning(
            stringTranslator,
            rowsNeedingFallback.map { it.productOrOptionData },
        )
        for (row in rowsNeedingFallback) {
            importLogger.logRowWarning(
                row = row,
                warning = warning,
            )
        }
    }

    private fun shouldDetectPastShipDateIssue(data: ProductOrOptionData): Boolean {
        return bothPublished(data) || data.status == ProductOrOptionStatus.DRAFT
    }

    private fun bothPublished(data: ProductOrOptionData): Boolean {
        val productPublished =
            (data.status?.toLifecycleState() ?: data.existingProduct?.lifecycleState ?: PUBLISHED) == PUBLISHED
        val optionPublished =
            (data.optionStatus?.toLifecycleState() ?: data.getExistingOption()?.lifecycleState ?: PUBLISHED) == PUBLISHED
        return productPublished && optionPublished
    }
}
