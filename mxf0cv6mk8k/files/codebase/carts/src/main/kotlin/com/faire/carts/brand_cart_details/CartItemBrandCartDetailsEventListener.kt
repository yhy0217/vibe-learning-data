@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.RETAILER_CART_UPDATE
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.SYSTEM_CART_UPDATE
import com.faire.carts.persistence.DbCartItem
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.haveColumnsChanged
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val RELEVANT_PROPERTIES = setOf(
    DbCartItem::quantity.name,
    DbCartItem::priceCents.name,
    DbCartItem::currency.name,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartItemBrandCartDetailsEventListener @Inject constructor(
    private val jobPublisher: Provider<JobPublisher>,
    private val sessionDataProvider: Provider<SessionDataProvider>,
    private val settings: Provider<Settings>,
) : PostInsertEventListener, PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostInsert(event: PostInsertEvent?) {
        val cartItem = event?.entity as? DbCartItem ?: return
        publishJob(cartItem)
    }

    override fun onPostUpdate(event: PostUpdateEvent?) {
        val cartItem = event?.entity as? DbCartItem ?: return
        if (!event.haveColumnsChanged(RELEVANT_PROPERTIES)) return
        publishJob(cartItem)
    }

    private fun publishJob(cartItem: DbCartItem) {
        if (!settings.get().get(LoggingMdc.rootOperationIdOrNew(), ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203)) return

        val job = if (sessionDataProvider.get().get()?.retailerToken != null) {
            RetailerRecomputeBrandCartDetailsJob(setOf(cartItem.brandCartToken), RETAILER_CART_UPDATE)
        } else {
            SystemRecomputeBrandCartDetailsJob(setOf(cartItem.brandCartToken), SYSTEM_CART_UPDATE)
        }
        jobPublisher.get().publish(job)
    }
}
