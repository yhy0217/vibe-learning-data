// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionManager
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
internal class AvailableUnitsChangeCacheInvalidationHibernateListener @Inject constructor(
    private val transactionManager: TransactionManager,
    private val orderingProductInventoryCache: OrderingProductInventoryCache,
) : PostInsertEventListener, PostUpdateEventListener {
    override fun onPostInsert(event: PostInsertEvent) {
        val entity = event.entity as? DbBackendProductOptionInventoryUnit ?: return
        updateCache(transactionManager.joinReadOnly()!!, entity)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbBackendProductOptionInventoryUnit ?: return
        updateCache(transactionManager.joinReadOnly()!!, entity)
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    private fun updateCache(session: ReadSession, entity: DbBackendProductOptionInventoryUnit) {
        orderingProductInventoryCache.setCacheValuesIfPresentInPostCommit(
            session = session,
            values = listOf(entity.productOptionToken to InventoryInformation(entity.availableUnits, entity.updatedAt)),
        )
    }
}
