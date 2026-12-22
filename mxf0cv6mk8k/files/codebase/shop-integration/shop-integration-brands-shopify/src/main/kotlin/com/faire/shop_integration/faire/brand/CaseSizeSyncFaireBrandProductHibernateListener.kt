package com.faire.shop_integration.faire.brand

import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@Suppress("MustHaveTypedSessionWithDbEntity")
internal class CaseSizeSyncFaireBrandProductHibernateListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactionManager: TransactionManager,
) : PostUpdateEventListener {

    override fun onPostUpdate(event: PostUpdateEvent) {
        val entity = event.entity as? DbFaireBrandProduct ?: return
        if (!event.havePropertiesChanged(setOf(DbFaireBrandProduct::unitMultiplier))) return

        val brandToken = entity.brand_token
        val productToken = entity.token

        val session = transactionManager.joinReadWrite() ?: return

        session.addPreCommitTask {
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@addPreCommitTask
            if (dbBrandLink.shopifySellingMethod == ShopifySellingMethod.UNIT) return@addPreCommitTask

            val dbProduct = FaireBrandProductQueries.findByTokenOrNull(session, productToken)
                ?: return@addPreCommitTask
            val faireOptionTokens = dbProduct.options.map { it.token }

            val dbBrandProductOptionMatches = BrandProductOptionMatchQueries.findMatchedByFaireOptionTokens(
                session = session,
                brandLinkId = dbBrandLink.id,
                faireOptionTokens = faireOptionTokens,
            )
            if (dbBrandProductOptionMatches.isEmpty()) return@addPreCommitTask

            val matchedPosOptionIds = dbBrandProductOptionMatches.mapNotNull { it.posProductOptionId }
            val optionMatchIds = dbBrandProductOptionMatches.mapToSet { it.id }

            if (dbBrandLink.inventory_sync_enabled && matchedPosOptionIds.isNotEmpty()) {
                jobPublisherProvider.get().publish(
                    PushFaireBrandInventoryForPosOptionsJob(
                        identifierToken = dbBrandLink.token,
                        posProductOptionIds = matchedPosOptionIds,
                        triggeredBy = FaireInventoryUpdater.InventoryPushType.UNIT_MULTIPLIER_CHANGE,
                    ),
                )
            }

            if (dbBrandLink.pushPrices && optionMatchIds.isNotEmpty()) {
                jobPublisherProvider.get().publish(
                    FaireBrandPricePusherJob(
                        identifierToken = dbBrandLink.token,
                        faireProductId = dbProduct.id,
                        optionMatchIds = optionMatchIds,
                        preserveMarginOnFaire = true,
                        pushPricesOnlyIfPriceSyncIsOn = true,
                    ),
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
