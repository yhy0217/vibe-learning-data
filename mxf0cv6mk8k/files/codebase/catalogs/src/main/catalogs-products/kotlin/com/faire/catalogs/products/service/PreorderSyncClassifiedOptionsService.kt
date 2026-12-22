package com.faire.catalogs.products.service

import com.faire.api.requireRequest
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val RECENTLY_CLASSIFIED_DAYS = 7
private const val MAX_CLASSIFIED_AFTER_MILLIS = 253_402_300_799_000L

/**
 * Converts the `classificationLastUpdatedAt` query param to a time, rejecting values that are not epoch millis
 * between 1970 and the year 9999.
 */
internal fun Long?.toClassifiedAfter(): DateTime? {
    if (this == null) return null
    requireRequest(this in 0..MAX_CLASSIFIED_AFTER_MILLIS) {
        "classificationLastUpdatedAt must be epoch milliseconds"
    }
    return toDateTime()
}

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncClassifiedOptionsService @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {
    fun getProducts(
        brandToken: Token<BRAND>,
        classifiedAfter: DateTime?,
        pageNumber: Int,
        pageSize: Int,
    ): PreorderSyncClassifiedProducts {
        val earliestClassifiedAt = getClassifiedAtCutoffTime(classifiedAfter)
        return transactor.callPrimaryReadOnly { session ->
            val page = BrandProductsQueries.getPreorderSyncClassifiedProducts(
                session = session,
                brandToken = brandToken,
                earliestClassifiedAt = earliestClassifiedAt,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )

            PreorderSyncClassifiedProducts(
                products = wireAdapter.toWire(page.results),
                totalResults = page.totalCount,
                classifiedOptionTokens = BrandProductsQueries.findPreorderSyncClassifiedOptionTokens(
                    session = session,
                    productTokens = page.results.map { it.token },
                    earliestClassifiedAt = earliestClassifiedAt,
                ),
            )
        }
    }

    fun getProductCount(
        brandToken: Token<BRAND>,
        classifiedAfter: DateTime?,
    ): PreorderSyncClassifiedProductCount {
        val earliestClassifiedAt = getClassifiedAtCutoffTime(classifiedAfter)
        return transactor.callPrimaryReadOnly { session ->
            val draft = BrandProductsQueries.getPreorderSyncClassifiedProductCount(
                session = session,
                brandToken = brandToken,
                lifecycleState = DRAFT,
                earliestClassifiedAt = earliestClassifiedAt,
            )
            val published = BrandProductsQueries.getPreorderSyncClassifiedProductCount(
                session = session,
                brandToken = brandToken,
                lifecycleState = PUBLISHED,
                earliestClassifiedAt = earliestClassifiedAt,
            )
            PreorderSyncClassifiedProductCount(
                draftCount = draft,
                publishedCount = published,
                notAppliedCount = BrandProductsQueries.getPreorderSyncClassifiedNotAppliedProductCount(
                    session = session,
                    brandToken = brandToken,
                    earliestClassifiedAt = earliestClassifiedAt,
                ),
            )
        }
    }

    /**
     * Options count as classified when they were updated on or after the returned time. [classifiedAfter] narrows the
     * recent window so only options updated strictly after it count, such as those since a brand dismissed a banner.
     */
    private fun getClassifiedAtCutoffTime(classifiedAfter: DateTime?): DateTime {
        val recentCutoff = clock.currentDateTime().minusDays(RECENTLY_CLASSIFIED_DAYS)
        val afterCutoff = classifiedAfter?.plusMillis(1) ?: return recentCutoff
        return if (afterCutoff.isAfter(recentCutoff)) afterCutoff else recentCutoff
    }

    data class PreorderSyncClassifiedProducts(
        val products: List<Product>,
        val totalResults: Long,
        val classifiedOptionTokens: Set<Token<PRODUCT_OPTION>>,
    )

    data class PreorderSyncClassifiedProductCount(
        val draftCount: Long,
        val publishedCount: Long,
        val notAppliedCount: Long,
    )
}
