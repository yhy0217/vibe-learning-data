package com.faire.shop_integration.faire.brand

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.haveColumnsChanged
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val SHOP_CURRENCY_COLUMNS = setOf(DbFaireBrand::shopCurrency.name)

/**
 * Hibernate listener that triggers a job to revalidate Shopify products if a brand's shop currency is updated.
 *
 * This is needed because we have a check in [ShopifyDbPosProductValidator] that Shopify products must have a price in
 * either the brand's currency or USD before they can be imported. If a brand changes their currency the status of that
 * check may change, so we need to revalidate all off the brand's products.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@Singleton
internal class BrandShopCurrencyUpdatedEntityListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {
    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity
        if (entity !is DbFaireBrand || !event.haveColumnsChanged(SHOP_CURRENCY_COLUMNS)) return
        jobPublisherProvider.get().publish(ValidateShopifyProductsForBrandJob(entity.token))
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
