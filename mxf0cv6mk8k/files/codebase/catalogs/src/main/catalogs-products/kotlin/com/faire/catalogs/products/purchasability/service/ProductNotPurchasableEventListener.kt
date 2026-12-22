package com.faire.catalogs.products.purchasability.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductStatesData
import com.faire.catalogs.products.purchasability.ProductNotPurchasableEvent
import com.faire.core.event.EventPublisher
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
internal class ProductNotPurchasableEventListener @Inject constructor(
    private val eventPublisherProvider: Provider<EventPublisher>,
) : PostUpdateEventListener {
    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent?) {
        val dbProduct = event?.entity as? DbCatalogProduct ?: return

        val propertyNamesWithIndex = event.persister.propertyNames.withIndex()

        val statesIndex = propertyNamesWithIndex.single { nameWithIndex ->
            nameWithIndex.value == DbCatalogProduct::states.name
        }.index
        val oldStates = event.oldState[statesIndex] as DbCatalogProductStatesData
        val newStates = event.state[statesIndex] as DbCatalogProductStatesData

        val oldLifecycleState = oldStates.lifecycleState
        val newLifecycleState = newStates.lifecycleState
        val lifecycleStateNoLongerPurchasable = (oldLifecycleState == PUBLISHED && newLifecycleState != PUBLISHED)

        val oldProductState = oldStates.state
        val newProductState = newStates.state
        val productStateNoLongerPurchasable = (oldProductState == FOR_SALE && newProductState != FOR_SALE)

        if (lifecycleStateNoLongerPurchasable || productStateNoLongerPurchasable) {
            eventPublisherProvider.get().publish(
                ProductNotPurchasableEvent(
                    token = dbProduct.token,
                    version = dbProduct.version,
                    lifecycleState = dbProduct.states.lifecycleState,
                    productState = dbProduct.states.state,
                    brandToken = dbProduct.brandToken,
                ),
            )
        }
    }
}
