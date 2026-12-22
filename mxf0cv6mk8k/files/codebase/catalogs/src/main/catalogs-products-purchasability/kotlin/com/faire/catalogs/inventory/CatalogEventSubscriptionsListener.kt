@file:TagProductArea(ProductArea.INVENTORY)

package com.faire.catalogs.inventory

import com.faire.catalogs.persistence.replicated.entities.DbCatalogEventSubscription
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.EventSubscriptionType
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
internal class CatalogEventSubscriptionsListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val dbCatalogEventSubscription = event.entity as? DbCatalogEventSubscription ?: return
        if (dbCatalogEventSubscription.eventType != EventSubscriptionType.BACK_IN_STOCK) {
            return
        }
        onPostSaved(dbCatalogEventSubscription.productOptionToken)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbCatalogEventSubscription = event.entity as? DbCatalogEventSubscription ?: return
        if (dbCatalogEventSubscription.eventType != EventSubscriptionType.BACK_IN_STOCK) {
            return
        }
        onPostSaved(dbCatalogEventSubscription.productOptionToken)
    }

    private fun onPostSaved(productOptionToken: Token<PRODUCT_OPTION>?) {
        if (productOptionToken == null) {
            return
        }
        jobPublisherProvider.get().publish(
            CalculateBackInStockCatalogEventSubscriptionsJob(
                productOptionToken = productOptionToken,
            ),
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
