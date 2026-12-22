package com.faire.shop_integration.faire.brand.sync.product.status

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.product_match.FaireProductLifecycleStateChangedJob
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

@Singleton
internal class BrandProductStatusSyncService @Inject constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) {
    fun shouldTriggerStatusSyncForProductUpdate(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ): Boolean {
        return getPosProductIdsToTriggerStatusSyncFor(
            posLinkToken,
            mapOf(posProductId to posProductChangeSet),
        ).contains(posProductId)
    }

    fun getPosProductIdsToTriggerStatusSyncFor(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductChangeSets: Map<Id<DbPosProduct>, ChangeSet>,
    ): Set<Id<DbPosProduct>> {
        if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForPosLink(posLinkToken)) {
            return setOf()
        }

        return transactor.callPrimaryReadOnly { session ->
            posProductChangeSets
                .filter { (posProductId, posProductChangeSet) ->
                    isPosProductChangeEligibleForStatusSync(
                        session,
                        posLinkToken,
                        posProductId,
                        posProductChangeSet,
                    )
                }
                .keys
        }
    }

    fun triggerProductStatusSyncFor(posLinkToken: Token<RETAILER_POS_LINK>, posProductIds: Collection<Id<DbPosProduct>>) {
        val jobs = posProductIds.map { posProductId ->
            FaireProductLifecycleStateChangedJob(
                posLinkToken = posLinkToken,
                posProductId = posProductId,
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            )
        }
        jobPublisher.publishInBatch(jobs)
    }

    private fun isPosProductChangeEligibleForStatusSync(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ): Boolean {
        val dbPosProduct = session.load(posProductId)

        return PosProductStatusSyncEligibilityEvaluator.isEligibleForStatusSync(
            posProductChangeSet = posProductChangeSet,
            posProductStatus = dbPosProduct.status,
            posProductDeleted = dbPosProduct.deleted,
            log = getEligibilityInfoLogger(posLinkToken, posProductId),
        )
    }

    private fun getEligibilityInfoLogger(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): (String) -> Unit {
        return { message ->
            logger.filteredInfo(posLinkToken) {
                "$message for posLinkToken $posLinkToken, posProductId $posProductId"
            }
        }
    }
}
