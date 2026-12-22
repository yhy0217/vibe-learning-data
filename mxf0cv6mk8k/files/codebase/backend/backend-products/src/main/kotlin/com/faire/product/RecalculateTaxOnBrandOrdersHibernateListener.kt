// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand_orders.taxes.RecalculateTaxOnBrandOrdersWithProductJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister
import java.time.Duration
import java.time.Instant

private val FALLBACK_THROTTLE_WINDOW = Duration.ofSeconds(2)

private val logger = Logger.getLogger(ProductArea.TAXES)

@Singleton
internal class RecalculateTaxOnBrandOrdersHibernateListener @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
    private val redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val settings: Settings,
) : PostUpdateEventListener, PostInsertEventListener {
    /**
     * This redis cache leverages the fact that the `expireMillis` acts as a Time-To-Live value. When we pass in the
     * same [CacheKey] multiple times from different instances in the pool, they will all have the same "view" of the
     * redis cache. If an entity is requested to be bumped in several workers at once, this will avoid re-publishing the
     * same job between multiple nodes.
     */
    private val recalculateTaxForProductThrottleTable by lazy {
        redisOnlyCacheProvider.getRedisCache<Token<PRODUCT>, ThrottleTableValue>(
            cacheName = "RecalculateTaxOnBrandOrders.productThrottlingTable",
            // the throttle window will be set by the code that uses this cache so this value is just a fallback and won't
            // generally be used.
            expireMillis = FALLBACK_THROTTLE_WINDOW.toMillis(),
            valueTypeLiteral = typeLiteral<ThrottleTableValue>(),
            productArea = ProductArea.TAXES,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        maybePublishJob(event.entity)
    }

    override fun onPostInsert(event: PostInsertEvent) {
        maybePublishJob(event.entity)
    }

    private fun maybePublishJob(entity: Any) {
        val dbProductOptionTaxProfile = (entity as? DbBackendProductOptionTaxProfile) ?: return

        val productToken = dbProductOptionTaxProfile.productOption?.product?.token
        // If the product token doesn't exist in the DB yet, then it's delayed replication, which by definition
        // means it can't have been ordered so there are no orders to update and we can safely skip.
        if (productToken == null) {
            logger.info(
                message = "Skipping recalculation of tax on brand orders because product does not exist (yet) in DB.",
                metadata = mutableMapOf(
                    "optionToken" to dbProductOptionTaxProfile.productOptionToken,
                ),
            )
            return
        }

        val hasRecentlyBeenRequested = !recalculateTaxForProductThrottleTable.get(productToken).isEmpty()
        if (hasRecentlyBeenRequested) {
            return
        }

        val throttleWindow = settings.get(ProductTaxSettings.RECALCULATE_TAX_ON_BRAND_ORDERS_THROTTLE_WINDOW).duration
        jobPublisher.publish(RecalculateTaxOnBrandOrdersWithProductJob(productToken), throttleWindow)
        recalculateTaxForProductThrottleTable.setAsync(
            key = productToken,
            value = ThrottleTableValue(clock.currentInstant()),
            expiryOverride = throttleWindow,
        )
    }

    private data class ThrottleTableValue(
        val requestedAt: Instant,
    )
}
