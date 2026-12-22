package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.product_change_history.persistence.queries.ProductChangeHistoryEntryQueries
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.PRODUCT_CHANGE_HISTORY_EXPOSED_TTL_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toOffsetDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.GetProductChangeHistorySummaryResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Service for fetching and building product change history summaries for a product.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistorySummaryReader @Inject constructor(
    private val transactor: Transactor,
    private val productChangeHistorySummaryVersionsFetcher: ProductChangeHistorySummaryVersionsFetcher,
    private val productChangeHistorySummaryResponseBuilder: ProductChangeHistorySummaryResponseBuilder,
    private val settings: Settings,
    private val clock: Clock,
) {
    fun getProductChangeHistorySummary(
        productToken: Token<PRODUCT>,
        maxVersionId: String?,
        maxChangedAtTimestamp: Long?,
        pageSize: Int,
    ): GetProductChangeHistorySummaryResponse {
        // This uses a two-step query to ensure that if any change entry belonging to a version is returned,
        // then all change entries for that version will be returned.
        val enabledFieldTypes = settings.get(EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES)
        val ttlDays = settings.get(PRODUCT_CHANGE_HISTORY_EXPOSED_TTL_DAYS)
        val minChangedAt = clock.currentDateTime().minusDays(ttlDays).toOffsetDateTime().toLocalDateTime()
        val (sortedVersionSummaries, entries) = transactor.callPrimaryReadOnly { session ->
            // Phase 1: Get version IDs for the current page
            val versionSummaries = productChangeHistorySummaryVersionsFetcher.getVersionIdsForProduct(
                session = session,
                productToken = productToken,
                enabledFieldTypes = enabledFieldTypes,
                maxChangedAtTimestamp = maxChangedAtTimestamp,
                maxVersionId = maxVersionId,
                pageSize = pageSize,
                minChangedAt = minChangedAt,
            )

            // Phase 2: Fetch all entries for those specific versions
            val entries = ProductChangeHistoryEntryQueries.getChangeEntriesForVersions(
                session = session,
                productToken = productToken,
                versionIds = versionSummaries.map { it.versionId },
                enabledFieldTypes = enabledFieldTypes,
            ).map { it.toProductChangeHistoryEntryData(inventoryLocation = null) }

            Pair(versionSummaries, entries)
        }

        return productChangeHistorySummaryResponseBuilder.build(sortedVersionSummaries, entries)
    }
}
