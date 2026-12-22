package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_OPTION_IMPORT
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val RELEVANT_PROPERTIES = setOf(
    DbBrandProductOptionMatch::match_status,
    DbBrandProductOptionMatch::pos_product_option,
)

@Singleton
@Suppress("MustHaveTypedSessionWithDbEntity") // session is implicit in the hibernate listener
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportMatchListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    @Named("brandPosProductOptionImportEnableListeners")
    private val brandPosProductOptionImportEnableListeners: Boolean,
) : PostInsertEventListener, PostUpdateEventListener {
    override fun onPostInsert(event: PostInsertEvent) {
        val dbOptionMatch = event.entity as? DbBrandProductOptionMatch ?: return
        handle(dbOptionMatch)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbOptionMatch = event.entity as? DbBrandProductOptionMatch ?: return

        if (!event.havePropertiesChanged(RELEVANT_PROPERTIES)) return

        handle(dbOptionMatch)
    }

    private fun handle(dbOptionMatch: DbBrandProductOptionMatch) {
        if (!shouldPublishJob(dbOptionMatch)) return

        val posProductId = dbOptionMatch.pos_product_option?.product?.id
            ?: return

        jobPublisherProvider.get().publish(
            TriggerBrandPosProductOptionImportJob(
                posProductId = posProductId,
                brandLinkToken = dbOptionMatch.brand_link.token,
            ),
        )
    }

    private fun shouldPublishJob(dbOptionMatch: DbBrandProductOptionMatch): Boolean {
        return brandPosProductOptionImportEnableListeners &&
            dbOptionMatch.isMatched() &&
            dbOptionMatch.match_source != AUTOMATIC_BY_OPTION_IMPORT &&
            dbOptionMatch.pos_product_option?.product?.id != null
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
