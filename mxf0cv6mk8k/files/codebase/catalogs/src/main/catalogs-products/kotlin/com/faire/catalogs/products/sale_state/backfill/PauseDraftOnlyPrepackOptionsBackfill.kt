package com.faire.catalogs.products.sale_state.backfill

import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionTable
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettingsTable
import com.faire.catalogs.products.sale_state.service.ProductSaleAndOrderabilityRecomputer
import com.faire.catalogs.products.sale_state.service.ProductSaleStateManager
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityBackfill
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * One-off backfill for the population affected before [ProductSaleStateManager] started pausing draft-only
 * prepack options: products with at least one DRAFT prepack, no PUBLISHED prepack covering the same options, and
 * `enableOpenSizingForUnpublishedPrePacks == false`, which still report `FOR_SALE` even though every surface that
 * decides purchasability (the PDP filter, `UpdateCartValidator`, `brandAvailability`) already treats those
 * options as unsellable.
 *
 * [criteria] is a coarse, cheap superset (any product with a DRAFT prepack and the setting off, regardless of
 * whether a *different* option on the same product is covered by a published pack); [backfill] re-derives the
 * authoritative per-option answer via the same [ProductSaleAndOrderabilityRecomputer.recompute] path a live
 * prepack/inventory/settings change would take, so a product outside the exact target population is simply a
 * no-op write. Idempotent and resumable for the same reason: re-running finds nothing left to change.
 */
@MovedFrom("com.faire.catalogs.products.sale_state.PauseDraftOnlyPrepackOptionsBackfill")
@Singleton
@TagProductArea(ProductArea.PREPACKS)
@NotifyAfter("2026-11-30")
internal class PauseDraftOnlyPrepackOptionsBackfill @Inject constructor(
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
) : YawnExposedEntityBackfill<DbCatalogProduct, PRODUCT>() {

    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val productTokensWithDraftPrepack = Yawn.createProjectedDetachedCriteria(
            DbCatalogProductCollectionTable,
        ) { collections ->
            addEq(collections.state, ProductCollection.State.DRAFT)
            val items = join(collections.items)
            val productOptions = join(items._productOption)
            project(productOptions.productToken)
        }

        val productTokensWithOpenSizingDisabled = Yawn.createProjectedDetachedCriteria(
            DbCatalogProductPrepackSettingsTable,
        ) { settings ->
            addEq(settings.enableOpenSizingForUnpublishedPrePacks, false)
            project(settings.productToken)
        }

        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            add(YawnSubQueryRestrictions.`in`(products.token, productTokensWithDraftPrepack))
            add(YawnSubQueryRestrictions.`in`(products.token, productTokensWithOpenSizingDisabled))
            addEq(products.states.lifecycleState, Product.LifecycleState.PUBLISHED)
            addEq(products.states.state, Product.State.FOR_SALE)
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        // recomputeProductSaleState mutates managed entity fields directly; Hibernate's dirty checking flushes
        // those on commit regardless of the session's read-only flag, so dry-run must never call it - unlike a
        // backfill that only decides whether to call an explicit, separately-gated write.
        if (dryRun) return

        productSaleAndOrderabilityRecomputer.recompute(
            session = session,
            dbProduct = entity,
            shouldNotifyBackInStock = false,
        )
        session.update(entity)
    }
}
