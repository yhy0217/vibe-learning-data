package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.BACKORDERED
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.DUPLICATE
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.RECOVERED
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.STALE
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.SUPERSEDED
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.UNPUBLISHED
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductInventoryStatusTransitionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.DEDUPE_DAYS
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.MAX_PENDING_ROWS
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.NOTIFIED_REASONS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.persistence.WriteSession
import org.joda.time.DateTime

internal object BrandInventoryAlertDigestSuppressor {

    fun suppressionReasons(
        session: WriteSession,
        brandToken: Token<BRAND>,
        oldestFirstPending: List<DbProductInventoryStatusTransition>,
        now: DateTime,
        capEndsAt: DateTime? = null,
        maxPendingAgeHours: Int? = null,
    ): Map<DbProductInventoryStatusTransition, ProductInventoryStatusTransitionReason> {
        val newestByProduct = oldestFirstPending.associateBy { it.productToken }
        val productTokens = newestByProduct.keys
        val toStatuses = newestByProduct.values.mapToSet { it.toStatus }
        val productsByToken = ProductQueries.findByTokens(session, productTokens).associateBy { it.token }
        val currentStatusByProduct = ProductInventorySignalsQueries.findByTokens(session, productTokens)
            .associate { it.token to it.inventoryStatus }
        val recentlyNotified = ProductInventoryStatusTransitionQueries.findNotifiedProductStatusesByBrandTokenSince(
            session = session,
            brandToken = brandToken,
            productTokens = productTokens,
            toStatuses = toStatuses,
            reasons = NOTIFIED_REASONS,
            notifiedSince = now.minusDays(DEDUPE_DAYS),
            maxResults = MAX_PENDING_ROWS,
        )
        val newest = newestByProduct.values.toSet()
        return oldestFirstPending.mapNotNull { transition ->
            val product = productsByToken[transition.productToken]
            val currentStatus = currentStatusByProduct[transition.productToken]
            val eligibleAt = if (capEndsAt != null && capEndsAt.isAfter(transition.createdAt)) {
                capEndsAt
            } else {
                transition.createdAt
            }
            val reason = when {
                transition !in newest -> SUPERSEDED
                maxPendingAgeHours != null && eligibleAt.plusHours(maxPendingAgeHours).isBefore(now) -> STALE
                currentStatus != null &&
                    currentStatus != ProductInventoryStatus.UNKNOWN &&
                    currentStatus != transition.toStatus -> RECOVERED
                product == null || !product.isPublishedAndNotDeleted() -> UNPUBLISHED
                product.isFullyBackordered() -> BACKORDERED
                (transition.productToken to transition.toStatus) in recentlyNotified -> DUPLICATE
                else -> null
            }
            reason?.let { transition to it }
        }.toMap()
    }

    private fun DbCatalogProduct.isFullyBackordered(): Boolean {
        val options = getNonDeletedOptions()
        return options.isNotEmpty() && options.all { it.states.backorderedUntilDate != null }
    }
}
