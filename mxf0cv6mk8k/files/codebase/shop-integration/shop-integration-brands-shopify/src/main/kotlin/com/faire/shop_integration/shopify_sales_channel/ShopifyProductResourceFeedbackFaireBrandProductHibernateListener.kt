package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@Suppress("MustHaveTypedSessionWithDbEntity")
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class ShopifyProductResourceFeedbackFaireBrandProductHibernateListener @Inject internal constructor(
    private val shopifyProductResourceFeedbackServiceProvider: Provider<ShopifyProductResourceFeedbackService>,
    private val transactionManager: TransactionManager,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbFaireBrandProduct ?: return
        if (!event.havePropertiesChanged(setOf(DbFaireBrandProduct::lifecycle_state2))) return
        handleProduct(entity)
    }

    private fun handleProduct(dbProduct: DbFaireBrandProduct) {
        val brandToken = dbProduct.brand_token
        val productToken = dbProduct.token

        val session = transactionManager.joinReadOnly() ?: return
        session.addPostCommitTask {
            shopifyProductResourceFeedbackServiceProvider.get().updateFeedbackForFaireBrandProductUpdate(
                brandToken,
                productToken,
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
