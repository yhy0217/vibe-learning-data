package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.TransactionManager
import com.faire.persistence.havePropertiesChanged
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@Suppress("MustHaveTypedSessionWithDbEntity")
internal class BrandActiveShopifyIntegrationCacheHibernateListener @Inject internal constructor(
    private val transactionManager: TransactionManager,
    private val brandActiveShopifyIntegrationCacheProvider: Provider<BrandActiveShopifyIntegrationCache>,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        when (val entity = event.entity) {
            is DbBrandLink -> {
                handleBrandLinkStateChange(entity.faire_brand.token)
            }
            is DbPosLink -> {
                if (entity.posSource != SHOPIFY_SALES_CHANNEL_BRAND) return
                handlePosLinkStateChange(entity.id)
            }
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        when (val entity = event.entity) {
            is DbBrandLink -> {
                if (!event.havePropertiesChanged(setOf(DbBrandLink::linkState))) return
                handleBrandLinkStateChange(entity.faire_brand.token)
            }
            is DbPosLink -> {
                if (!event.havePropertiesChanged(setOf(DbPosLink::linkState))) return
                if (entity.posSource != SHOPIFY_SALES_CHANNEL_BRAND) return
                handlePosLinkStateChange(entity.id)
            }
        }
    }

    private fun handleBrandLinkStateChange(brandToken: Token<TokenType.BRAND>) {
        checkNotNull(transactionManager.joinReadOnly()) {
            "Hibernate listener is impossible outside of transaction"
        }.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            brandActiveShopifyIntegrationCacheProvider.get().invalidate(brandToken)
        }
    }

    private fun handlePosLinkStateChange(posLinkId: Id<DbPosLink>) {
        val session = checkNotNull(transactionManager.joinReadWrite()) {
            "Hibernate listener is impossible outside of transaction"
        }

        session.addPreCommitTask {
            val brandToken = BrandLinkQueries.findActiveBrandTokenByPosLinkId(session, posLinkId)
                ?: return@addPreCommitTask

            session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
                brandActiveShopifyIntegrationCacheProvider.get().invalidate(brandToken)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
