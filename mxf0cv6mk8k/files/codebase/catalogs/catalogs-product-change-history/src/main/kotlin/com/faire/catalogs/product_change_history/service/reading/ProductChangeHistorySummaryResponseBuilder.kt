package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetProductChangeHistorySummaryResponse
import com.faire.proto.data.LeanChangeVersion
import com.faire.proto.data.LeanProductFieldChange
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds a [GetProductChangeHistorySummaryResponse] from a page of version summaries and their
 * change entries.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@OpenForTesting
internal class ProductChangeHistorySummaryResponseBuilder @Inject constructor(
    private val productChangeHistoryActorBuilder: ProductChangeHistoryActorBuilder,
    private val productFieldChangeFilter: ProductFieldChangeFilter,
) {
    fun build(
        sortedVersionSummaries: List<ProductChangeHistorySummaryVersionsFetcher.VersionSummary>,
        changeEntries: List<ProductChangeHistoryEntryData>,
    ): GetProductChangeHistorySummaryResponse {
        if (sortedVersionSummaries.isEmpty()) {
            return GetProductChangeHistorySummaryResponse(
                changeVersions = listOf(),
            )
        }

        val changeVersions = buildLeanChangeVersions(sortedVersionSummaries, changeEntries)
        val paginationData = changeVersions.lastOrNull()?.let { buildPaginationData(it) }

        return GetProductChangeHistorySummaryResponse(
            changeVersions = changeVersions,
            paginationData = paginationData,
        )
    }

    private fun buildLeanChangeVersions(
        sortedVersionSummaries: List<ProductChangeHistorySummaryVersionsFetcher.VersionSummary>,
        changeEntries: List<ProductChangeHistoryEntryData>,
    ): List<LeanChangeVersion> {
        val entriesByVersion = changeEntries.groupBy { it.versionId }

        return sortedVersionSummaries.mapNotNull { summary ->
            val entries = entriesByVersion[summary.versionId] ?: return@mapNotNull null
            val sortedLeanFieldChanges = entries
                .asSequence()
                .filter { entry ->
                    productFieldChangeFilter.shouldIncludeEntry(entry)
                }.map { entry ->
                    LeanProductFieldChange(
                        operation = entry.changeOperation,
                        fieldType = entry.fieldType,
                    )
                }.sortedBy { ProductFieldChangeSortOrder.fieldTypeSortKey(it.fieldType!!) }
                .toList()

            if (sortedLeanFieldChanges.isEmpty()) {
                return@mapNotNull null
            }

            // The actor should be the same for all entries belonging to the same version
            val actor = productChangeHistoryActorBuilder.buildActor(entries.first())

            LeanChangeVersion(
                versionId = summary.versionId,
                fieldChanges = sortedLeanFieldChanges,
                actor = actor,
                changedAt = summary.maxChangedAt.millis,
            )
        }
    }

    private fun buildPaginationData(
        lastChangeVersion: LeanChangeVersion,
    ): GetProductChangeHistorySummaryResponse.ProductChangeHistoryPaginationData {
        return GetProductChangeHistorySummaryResponse.ProductChangeHistoryPaginationData(
            maxVersionId = lastChangeVersion.versionId,
            maxChangedAtTimestamp = lastChangeVersion.changedAt,
        )
    }
}
