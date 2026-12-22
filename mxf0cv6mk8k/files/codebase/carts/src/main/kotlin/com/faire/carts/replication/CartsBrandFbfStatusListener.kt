package com.faire.carts.replication

import com.faire.carts.CartSetting.ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603
import com.faire.carts.persistence.DbBrand
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.havePropertiesChanged
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class CartsBrandFbfStatusListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val settingsProvider: Provider<Settings>,
) : PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        if (!settingsProvider.get().get(LoggingMdc.rootOperationIdOrNew(), ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603)) {
            return
        }

        val dbBrand = (event.entity as? DbBrand) ?: return

        if (!event.havePropertiesChanged<DbBrand>(setOf(DbBrand::fulfilledByFaireStatus))) return

        jobPublisherProvider.get().publish(
            SyncBrandCartFbfBenefitsForBrandJob(brandToken = dbBrand.token),
        )
    }
}
