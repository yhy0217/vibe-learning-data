package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric.Source
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.getOldPropertyValue
import com.faire.persistence.haveColumnsChanged
import com.faire.persistence.havePropertiesChanged
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

// Hibernate registers `@Column` annotations on the private backing fields of
// [DbCatalogsProductOptionAvailableInventoryUnit], so `persister.propertyNames` carries the underscored field
// names. KProperty1 references on the public Kotlin wrappers would resolve to the (non-underscored) wrapper
// names and never match. We use string column names here to match what Hibernate actually tracks; column-name
// strings are already the contract used by `CatalogsProductOptionInventoryQueryableFetcher` HQL queries.
private val INVENTORY_TRACKED_COLUMNS = setOf("_replicatedOnHandUnits", "_replicatedCommittedUnits")

/**
 * On signal-relevant Hibernate `POST_UPDATE` events, publishes [MaybeRecomputeOptionInventorySignalsJob]
 * for affected options and a [MaybeRecomputeProductInventorySignalsJob] for the parent product. Sibling
 * of [InventoryInsightsSignalInputChangeHibernateEventListener] (units-sold input source).
 *
 * Option-job publishes funnel through [MaybeRecomputeOptionInventorySignalsJobHandler] for per-option
 * Redis dedup via the framework's [com.faire.core.jobqueue.DebouncerJobHandler] — repeated touches of
 * the same option within the debounce window are collapsed into a single [RecomputeOptionInventorySignalsJob].
 * Product-job publishes funnel through [MaybeRecomputeProductInventorySignalsJobHandler] for per-product
 * Redis dedup — option commits within the debounce window of a recent product-recompute are coalesced
 * into the in-flight job.
 *
 * A change to the option's `brandAvailability` republishes it. That column is where every selling method's
 * per-option order minimum is already resolved (case pack, per-option MOQ, open sizing, prepack), so watching
 * it covers all of them at once — product-level `minOrderQuantity` / `unitMultiplier` reach the signal only
 * through it and are deliberately not tracked here.
 *
 * Soft-delete transition (non-deleted -> deleted) publishes the product job ONLY — the deleted option's
 * signal is not recomputed (it would never surface to brands), but the parent rollup MUST run so the deleted
 * option's contribution is dropped via `product.getNonDeletedOptions()`.
 *
 * Undelete transition (deleted -> non-deleted) publishes both the option job and the product job —
 * the restored option must resurface and its contribution must be re-included in the parent rollup.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class InventorySignalUpdateListener @Inject constructor(
    // Provider breaks a Guice cycle: the listener is registered with the Hibernate session factory at
    // Transactor construction time, but JobPublisher transitively depends on Transactor.
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        when (val entity = event.entity) {
            is DbCatalogsProductOptionAvailableInventoryUnit -> {
                // Whitelist the tracked inventory fields explicitly. A naive blacklist (anything-but-version)
                // would never short-circuit because `DbTimestampedEntity.updatedAt` is rewritten on every
                // update by `UpdateTimestampListener.onPreUpdate` before PostUpdate fires.
                if (!event.haveColumnsChanged(INVENTORY_TRACKED_COLUMNS)) return

                publishOption(entity.productOptionToken)
                publishProduct(entity.productToken)
            }
            is DbCatalogProductOption -> {
                val oldStates = event.getOldPropertyValue(DbCatalogProductOption::states)
                val wasDeleted = oldStates?.isDeleted ?: false
                val isDeletedNow = entity.states.isDeleted

                if (isDeletedNow && !wasDeleted) {
                    // Transition: drop the deleted option from the parent rollup; do not recompute its signal —
                    // it would never surface to brands. The product rollup runs `product.getNonDeletedOptions()`,
                    // so this publish removes the deleted option's contribution from the product signal.
                    publishProduct(entity.productToken)
                    return
                }
                if (!isDeletedNow && wasDeleted) {
                    // Inverse transition (undelete, e.g. CatalogsUndeleteProductsBackfill): the option starts
                    // surfacing again, so recompute its signal AND add its contribution back to the parent rollup.
                    publishOption(entity.token)
                    publishProduct(entity.productToken)
                    return
                }
                if (isDeletedNow) return // still-deleted update — nothing to do

                // `backorderedUntilDate` lives on the embedded `states` data class, so compare it explicitly;
                // `brandAvailability` is a mapped column and goes through the persister.
                val brandAvailabilityChanged = event.havePropertiesChanged<DbCatalogProductOption>(
                    setOf(DbCatalogProductOption::brandAvailability),
                )
                val backorderedUntilDateChanged =
                    oldStates?.backorderedUntilDate != entity.states.backorderedUntilDate
                if (!brandAvailabilityChanged && !backorderedUntilDateChanged) return

                publishOption(entity.token)
                publishProduct(entity.productToken)
            }
            else -> Unit
        }
    }

    private fun publishOption(optionToken: Token<PRODUCT_OPTION>) {
        jobPublisherProvider.get().publish(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = setOf(optionToken)))
        OptionInventorySignalRecomputeRequestMetric.record(Source.INVENTORY_UPDATE, optionCount = 1)
    }

    private fun publishProduct(productToken: Token<PRODUCT>) {
        jobPublisherProvider.get().publish(
            MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(productToken)),
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
