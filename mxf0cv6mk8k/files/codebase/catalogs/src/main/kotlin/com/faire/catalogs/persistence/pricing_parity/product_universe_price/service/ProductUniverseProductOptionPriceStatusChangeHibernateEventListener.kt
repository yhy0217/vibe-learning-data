package com.faire.catalogs.persistence.pricing_parity.product_universe_price.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.jobs.ResolveProductUniverseProductOptionPricesJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.havePropertiesChanged
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Hibernate listener that fires after a [DbCatalogProductOptionPrice] is updated.
 *
 * For the affected product option token, publishes a [ResolveProductUniverseProductOptionPricesJob]
 * so that [DbCatalogProductUniverseProductOptionPrice] rows with status
 * [ProductUniverseProductOptionPriceStatus.PENDING] can be transitioned to
 * [ProductUniverseProductOptionPriceStatus.RESOLVED] outside the current Hibernate flush.
 *
 * Triggers when either [DbCatalogProductOptionPrice.retailPriceCents] or
 * [DbCatalogProductOptionPrice.currency] changes, so that a currency-only update
 * (same cent amount, different currency) also re-evaluates pending rows.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ProductUniverseProductOptionPriceStatusChangeHibernateEventListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = requiresPostCommitHandling(persister)

    override fun requiresPostCommitHandling(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        try {
            val entity = event.entity as? DbCatalogProductOptionPrice ?: return

            val priceChanged = event.havePropertiesChanged(
                setOf(
                    DbCatalogProductOptionPrice::retailPriceCents,
                    DbCatalogProductOptionPrice::currency,
                ),
            )
            if (!priceChanged) return

            val retailPriceCents = entity.retailPriceCents ?: return
            val entityCurrency = entity.currency ?: return

            jobPublisherProvider.get().publish(
                ResolveProductUniverseProductOptionPricesJob(
                    productOptionToken = entity.associatedProductOptionToken,
                    brandToken = entity.productOption.brandToken,
                    retailPriceCents = retailPriceCents,
                    currencyCode = entityCurrency.code,
                    productOptionPriceId = entity.id,
                ),
            )
        } catch (e: Exception) {
            logger.error(e, "Error in ProductUniverseProductOptionPriceStatusChangeHibernateEventListener onPostUpdate")
        }
    }
}
