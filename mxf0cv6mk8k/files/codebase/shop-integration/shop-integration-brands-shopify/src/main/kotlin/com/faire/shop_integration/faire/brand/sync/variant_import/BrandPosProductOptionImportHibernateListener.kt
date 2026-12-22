package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionVariation
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

// Uses a ThreadLocal because the singleton instance can be accessed from multiple threads
private val isHibernateListenerDisabled = ThreadLocal.withInitial { false }

private val RELEVANT_OPTION_PROPERTIES = setOf(
    DbFaireBrandProductOption::lifecycle_state2,
)

/**
 * Listens to changes to [DbFaireBrandProductOption] and [DbFaireBrandProductOptionVariation] and triggers a
 * [TriggerBrandPosProductOptionImportJob] if the product option is matched to a shopify product option, when:
 * - A new product option is created on Faire
 * - A product option's lifecycle state changes
 * - Variations were changed, since this can cause the product variation maps to become compatible.
 *   - A variation is created
 *   - A variation is deleted
 *   - A variation is updated (ordering changed)
 **/
@Singleton
@Suppress("MustHaveTypedSessionWithDbEntity")
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportHibernateListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactionManager: TransactionManager,
    @Named("brandPosProductOptionImportEnableListeners")
    private val brandPosProductOptionImportEnableListeners: Boolean,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        when (val entity = event.entity) {
            is DbFaireBrandProductOption -> handleOption(entity)
            is DbFaireBrandProductOptionVariation -> handleVariation(entity)
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        when (val entity = event.entity) {
            is DbFaireBrandProductOption -> {
                if (!event.havePropertiesChanged(RELEVANT_OPTION_PROPERTIES)) return
                handleOption(entity)
            }
            is DbFaireBrandProductOptionVariation -> handleVariation(entity)
        }
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        val variation = event.entity as? DbFaireBrandProductOptionVariation ?: return
        handleVariation(variation)
    }

    private fun handleVariation(variation: DbFaireBrandProductOptionVariation) {
        val productOption = variation.productOption ?: return
        handleOption(productOption)
    }

    /**
     * Disables this listener in the current thread until the end of the current block.
     */
    fun <T> disabled(block: () -> T): T {
        val initialValue = isHibernateListenerDisabled.get()
        isHibernateListenerDisabled.set(true)
        try {
            return block()
        } finally {
            isHibernateListenerDisabled.set(initialValue)
        }
    }

    private fun handleOption(productOption: DbFaireBrandProductOption) {
        if (!brandPosProductOptionImportEnableListeners) return
        if (isHibernateListenerDisabled.get()) return

        val session = transactionManager.joinReadWrite() ?: return
        session.addPreCommitTask {
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, productOption.product.brand_token)
                ?: return@addPreCommitTask

            val matchedPosProductIds = BrandProductOptionMatchQueries.getMatchedPosProductIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                faireBrandProductToken = productOption.productToken,
            )
            if (matchedPosProductIds.size != 1) return@addPreCommitTask

            jobPublisherProvider.get().publish(
                TriggerBrandPosProductOptionImportJob(
                    posProductId = matchedPosProductIds.single(),
                    brandLinkToken = dbBrandLink.token,
                ),
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
