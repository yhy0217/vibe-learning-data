package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import com.faire.persistence.WriteSession
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.event.spi.PreUpdateEvent
import org.hibernate.event.spi.PreUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private const val CONTINUE_HIBERNATE_EVENT_HANDLING = false

@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductLifecycleStateChangeHibernateEventListener @Inject constructor(
    private val transactionManager: TransactionManager,
) : PostUpdateEventListener, PreUpdateEventListener {
    @Inject // using field injection lets [DispatchingStateChangeListener] stay private
    private lateinit var dispatchingStateChangeListener: DispatchingStateChangeListener

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = requiresPostCommitHandling(persister)

    override fun requiresPostCommitHandling(persister: EntityPersister?): Boolean = false

    override fun onPreUpdate(event: PreUpdateEvent): Boolean {
        val entity = event.entity as? DbCatalogProduct
            ?: return CONTINUE_HIBERNATE_EVENT_HANDLING

        val oldLifecycleState = event.getOldPropertyValue(DbCatalogProduct::states)?.lifecycleState
            ?: return CONTINUE_HIBERNATE_EVENT_HANDLING // no change in lifecycle state
        val newLifecycleState = event.getNewPropertyValue(DbCatalogProduct::states)?.lifecycleState
            ?: return CONTINUE_HIBERNATE_EVENT_HANDLING // no change in lifecycle state

        if (oldLifecycleState == newLifecycleState) {
            return CONTINUE_HIBERNATE_EVENT_HANDLING // no change in lifecycle state
        }

        val session = checkNotNull(transactionManager.joinReadWrite()) {
            "No session available for pre-update event listener"
        }

        dispatchingStateChangeListener.beforeStateChange(session, entity, oldLifecycleState, newLifecycleState)

        return CONTINUE_HIBERNATE_EVENT_HANDLING
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val session by lazy {
            checkNotNull(transactionManager.joinReadWrite()) {
                "No session available for post-update event listener"
            }
        }

        when (val entity = event.entity) {
            is DbCatalogProduct -> onProductPostUpdate(session, entity, event)
            is DbCatalogProductOption -> onProductOptionPostUpdate(session, entity, event)
        }
    }

    private fun onProductPostUpdate(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        event: PostUpdateEvent,
    ) {
        val oldLifecycleState = event.getOldPropertyValue(DbCatalogProduct::states)?.lifecycleState
            ?: return // no change in lifecycle state
        val newLifecycleState = event.getNewPropertyValue(DbCatalogProduct::states)?.lifecycleState
            ?: return // no change in lifecycle state

        if (oldLifecycleState == newLifecycleState) return // no change in lifecycle state

        if (newLifecycleState == Product.LifecycleState.SOFT_DELETED) {
            dispatchingStateChangeListener.onProductDeleted(session, dbProduct)
        } else if (newLifecycleState == Product.LifecycleState.PUBLISHED) {
            if (event.getOldPropertyValue(DbCatalogProduct::firstPurchasableAt) == null) {
                dispatchingStateChangeListener.onProductFirstPublished(session, dbProduct)
            }
            dispatchingStateChangeListener.onProductPublished(session, dbProduct)
        }
    }

    private fun onProductOptionPostUpdate(
        session: WriteSession,
        dbProductOption: DbCatalogProductOption,
        event: PostUpdateEvent,
    ) {
        val oldLifecycleState = event.getOldPropertyValue(DbCatalogProductOption::states)?.lifecycleState
            ?: return // no change in lifecycle state
        val newLifecycleState = event.getNewPropertyValue(DbCatalogProductOption::states)?.lifecycleState
            ?: return // no change in lifecycle state

        if (oldLifecycleState == newLifecycleState) return // no change in lifecycle state

        if (newLifecycleState == Product.LifecycleState.SOFT_DELETED) {
            dispatchingStateChangeListener.onProductOptionDeleted(session, dbProductOption)
        }
    }

    @Singleton
    private class DispatchingStateChangeListener @Inject constructor(
        private val stateChangeListenersProvider: Provider<Set<CatalogsProductLifecycleStateChangeListener>>,
    ) : CatalogsProductLifecycleStateChangeListener {
        override fun onProductDeleted(session: WriteSession, dbProduct: DbCatalogProduct) {
            forEachListener { onProductDeleted(session, dbProduct) }
        }

        override fun onProductFirstPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
            forEachListener { onProductFirstPublished(session, dbProduct) }
        }

        override fun onProductPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
            forEachListener { onProductPublished(session, dbProduct) }
        }

        override fun onProductOptionDeleted(session: WriteSession, dbProductOption: DbCatalogProductOption) {
            forEachListener { onProductOptionDeleted(session, dbProductOption) }
        }

        override fun beforeStateChange(
            session: WriteSession,
            dbProduct: DbCatalogProduct,
            oldState: Product.LifecycleState,
            newState: Product.LifecycleState,
        ) {
            forEachListener { beforeStateChange(session, dbProduct, oldState, newState) }
        }

        private inline fun forEachListener(action: CatalogsProductLifecycleStateChangeListener.() -> Unit) {
            stateChangeListenersProvider.get().forEach(action)
        }
    }
}
