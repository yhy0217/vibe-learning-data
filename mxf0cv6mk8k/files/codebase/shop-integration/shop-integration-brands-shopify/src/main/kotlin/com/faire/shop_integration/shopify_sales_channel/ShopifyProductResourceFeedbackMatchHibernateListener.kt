package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.TransactionManager
import com.faire.persistence.getOldPropertyValue
import com.faire.persistence.havePropertiesChanged
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val TRACKED_PROPERTIES = setOf(
    DbBrandProductOptionMatch::match_status,
    DbBrandProductOptionMatch::pos_product_option,
)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class ShopifyProductResourceFeedbackMatchHibernateListener @Inject internal constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactionManager: TransactionManager,
) : PostInsertEventListener, PostUpdateEventListener {
    override fun onPostInsert(event: PostInsertEvent) {
        val dbOptionMatch = event.entity as? DbBrandProductOptionMatch ?: return
        if (dbOptionMatch.match_status != MATCHED) return
        val dbPosProduct = dbOptionMatch.pos_product_option?.product ?: return
        if (dbPosProduct.pos_link.posSource != SHOPIFY_SALES_CHANNEL_BRAND) return
        publishFeedbackJob(
            posLinkToken = dbPosProduct.pos_link.token,
            posProductId = dbPosProduct.id,
        )
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbOptionMatch = event.entity as? DbBrandProductOptionMatch ?: return
        if (!event.havePropertiesChanged(TRACKED_PROPERTIES)) return

        val oldPosProductOption = event.getOldPropertyValue(DbBrandProductOptionMatch::pos_product_option)
        val newPosProduct = dbOptionMatch.pos_product_option?.product

        // If the faire product option was just matched to a different pos product option, publish feedback for the old
        // pos product to update its feedback in Shopify.
        if (oldPosProductOption != null && oldPosProductOption != dbOptionMatch.pos_product_option) {
            val oldPosProduct = oldPosProductOption.product
            if (oldPosProduct.pos_link.posSource == SHOPIFY_SALES_CHANNEL_BRAND) {
                publishFeedbackJob(
                    posLinkToken = oldPosProduct.pos_link.token,
                    posProductId = oldPosProduct.id,
                )
            }
        }

        // Update feedback in Shopify for the new pos product.
        if (newPosProduct != null && newPosProduct.pos_link.posSource == SHOPIFY_SALES_CHANNEL_BRAND) {
            val oldMatchStatus = event.getOldPropertyValue(DbBrandProductOptionMatch::match_status)
            // If the match status was not MATCHED and is still not MATCHED, we do not need to publish feedback.
            val isMatched = dbOptionMatch.match_status == MATCHED
            val wasMatched = oldMatchStatus == MATCHED
            if (isMatched || wasMatched) {
                publishFeedbackJob(
                    posLinkToken = newPosProduct.pos_link.token,
                    posProductId = newPosProduct.id,
                )
            }
        }
    }

    private fun publishFeedbackJob(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ) {
        val session = transactionManager.joinReadOnly() ?: return
        session.addPostCommitTask {
            jobPublisherProvider.get().publish(
                TriggerPostShopifyProductResourceFeedbackJob(
                    posLinkToken = posLinkToken,
                    posProductId = posProductId,
                ),
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false
}
