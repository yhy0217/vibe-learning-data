package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.havePropertiesChanged
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

/**
 * Publishes [RecomputeBrandInventorySignalsJob] when a brand's [DbCatalogBrand.lowStockLeadTimeDays] is
 * mutated, so the new threshold is applied to all of the brand's product-option signals via fan-out.
 *
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BrandLowStockLeadTimeChangeListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbBrand = event.entity as? DbCatalogBrand ?: return
        if (!event.havePropertiesChanged<DbCatalogBrand>(setOf(DbCatalogBrand::lowStockLeadTimeDays))) return

        jobPublisherProvider.get().publish(RecomputeBrandInventorySignalsJob(brandToken = dbBrand.token))
    }
}
