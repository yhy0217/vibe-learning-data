package com.faire.catalogs.products.purchasability.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.purchasability.ProductInitialFirstPurchasableAtSetEvent
import com.faire.core.event.EventPublisher
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val FIRST_PURCHASABLE_AT_NAME = DbCatalogProduct::firstPurchasableAt.name

@Singleton
internal class ProductFirstPurchasableAtEventListener @Inject constructor(
    private val eventPublisherProvider: Provider<EventPublisher>,
) : PostInsertEventListener, PostUpdateEventListener {
    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        val dbProduct = event.entity as? DbCatalogProduct ?: return

        if (dbProduct.firstPurchasableAt != null) {
            eventPublisherProvider.get().publish(
                ProductInitialFirstPurchasableAtSetEvent(
                    version = dbProduct.version,
                    token = dbProduct.token,
                    brandToken = dbProduct.brandToken,
                    firstPurchasableAt = dbProduct.firstPurchasableAt!!,
                ),
            )
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbProduct = event.entity as? DbCatalogProduct ?: return
        val propertyNamesWithIndex = event.persister.propertyNames.withIndex()
        val firstPurchasableAtWithIndex = propertyNamesWithIndex.single { nameWithIndex ->
            nameWithIndex.value == FIRST_PURCHASABLE_AT_NAME
        }
        val firstPurchasableAtIndex = firstPurchasableAtWithIndex.index

        // Publish the event if firstPurchasableAt has changed from null to not null during the update
        val oldState = event.oldState[firstPurchasableAtIndex]
        val newState = event.state[firstPurchasableAtIndex]
        if (oldState == null && newState != null) {
            eventPublisherProvider.get().publish(
                ProductInitialFirstPurchasableAtSetEvent(
                    token = dbProduct.token,
                    version = dbProduct.version,
                    brandToken = dbProduct.brandToken,
                    firstPurchasableAt = dbProduct.firstPurchasableAt!!,
                ),
            )
        }
    }
}
