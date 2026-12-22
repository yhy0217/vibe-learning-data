package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionManager
import com.faire.products.inventory.OrderingProductInventoryCache
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
internal class AvailableUnitsChangeCacheInvalidationListener @Inject constructor(
    private val transactionManager: TransactionManager,
    private val orderingProductInventoryCache: Provider<OrderingProductInventoryCache>,
) : PostInsertEventListener, PostUpdateEventListener {
    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity as? DbCatalogsProductOptionAvailableInventoryUnit ?: return
        updateCache(transactionManager.joinReadOnly()!!, entity)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbCatalogsProductOptionAvailableInventoryUnit ?: return
        updateCache(transactionManager.joinReadOnly()!!, entity)
    }

    private fun updateCache(session: ReadSession, entity: DbCatalogsProductOptionAvailableInventoryUnit) {
        orderingProductInventoryCache.get().setCacheValuesIfPresentInPostCommit(
            session = session,
            values = listOf(entity.productOptionToken to InventoryInformation(entity.availableUnits, entity.updatedAt)),
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(p0: EntityPersister?): Boolean = false
}
