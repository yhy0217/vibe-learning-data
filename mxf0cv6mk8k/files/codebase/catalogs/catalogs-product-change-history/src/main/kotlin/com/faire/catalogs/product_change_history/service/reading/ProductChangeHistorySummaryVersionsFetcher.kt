package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toOffsetDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductFieldChange
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Service for fetching a page of product change history versions for a product
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistorySummaryVersionsFetcher @Inject constructor(
    private val catalogsDatabase: CatalogsDatabase,
) {
    fun getVersionIdsForProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        enabledFieldTypes: Set<ProductFieldChange.FieldType>,
        maxChangedAtTimestamp: Long?,
        maxVersionId: String?,
        pageSize: Int,
        minChangedAt: LocalDateTime,
    ): List<VersionSummary> {
        return if (maxChangedAtTimestamp == null || maxVersionId == null) {
            getFirstPageOfProductChangeVersions(session, productToken, enabledFieldTypes, pageSize, minChangedAt)
        } else {
            getNextPageOfProductChangeVersions(
                session = session,
                productToken = productToken,
                enabledFieldTypes = enabledFieldTypes,
                maxChangedAtTimestamp = maxChangedAtTimestamp,
                maxVersionId = maxVersionId,
                pageSize = pageSize,
                minChangedAt = minChangedAt,
            )
        }
    }

    private fun getFirstPageOfProductChangeVersions(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        enabledFieldTypes: Set<ProductFieldChange.FieldType>,
        pageSize: Int,
        minChangedAt: LocalDateTime,
    ): List<VersionSummary> {
        return catalogsDatabase.productChangeHistoryEntryQueries.getVersionIdsForProductFirstPage(
            productToken = productToken.toString(),
            enabledFieldTypes = enabledFieldTypes.mapToSet { it.name },
            pageSize = pageSize.toLong(),
            minChangedAt = minChangedAt,
        ).executeAsList().map { result ->
            VersionSummary(
                versionId = result.version_id,
                maxChangedAt = DateTime(
                    result.max_changed_at!!.atZone(ZoneOffset.UTC).toInstant()?.toEpochMilli(),
                ),
            )
        }
    }

    private fun getNextPageOfProductChangeVersions(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        enabledFieldTypes: Set<ProductFieldChange.FieldType>,
        maxChangedAtTimestamp: Long?,
        maxVersionId: String,
        pageSize: Int,
        minChangedAt: LocalDateTime,
    ): List<VersionSummary> {
        val maxChangedAt = DateTime(maxChangedAtTimestamp).toOffsetDateTime().toLocalDateTime()
        return catalogsDatabase.productChangeHistoryEntryQueries.getVersionIdsForProductNextPage(
            productToken = productToken.toString(),
            enabledFieldTypes = enabledFieldTypes.mapToSet { it.name },
            maxChangedAt = maxChangedAt,
            maxVersionId = maxVersionId,
            pageSize = pageSize.toLong(),
            minChangedAt = minChangedAt,
        ).executeAsList().map { result ->
            VersionSummary(
                versionId = result.version_id,
                maxChangedAt = DateTime(
                    result.max_changed_at!!.atZone(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
                ),
            )
        }
    }

    data class VersionSummary(
        val versionId: String,
        val maxChangedAt: DateTime,
    )
}
