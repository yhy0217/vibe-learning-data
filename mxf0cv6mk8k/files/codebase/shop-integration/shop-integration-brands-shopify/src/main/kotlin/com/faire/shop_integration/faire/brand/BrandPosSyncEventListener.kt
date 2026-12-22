package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandPosProductMatchRecomputer
import com.faire.shop_integration.faire.brand.product_match.FaireProductUnlister
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.brandorder.CancelSingleFaireBrandOrderJob
import com.faire.shop_integration.faire.brand.sync.brandorder.PushSingleFaireBrandOrderFulfillmentJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_BULK_UPDATE_EVENT
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.listener.PosProductOptionData
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@Singleton
internal class BrandPosSyncEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val posLinkScoping: PosLinkScoping,
    private val brandPosProductMatchRecomputer: BrandPosProductMatchRecomputer,
    private val faireProductUnlister: FaireProductUnlister,
) : PosSyncEventListener {

    @Trace
    override fun onPosProductOptionsDeleted(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductOptions: Set<PosProductOptionData>,
    ) {
        val posOptionIds = posProductOptions.mapNotNull { it.id }
        faireProductUnlister.publishUnlistJobs(
            faireProductUnlister.resolveForDeletedPosProductOptions(posLinkToken, posOptionIds),
        )
        brandPosProductMatchRecomputer.recomputeMatchStatusesForPosProductOptions(posLinkToken, posOptionIds)
    }

    @Trace
    override fun onInventoryCountUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductOptions: Set<PosProductOptionData>,
    ) {
        posLinkScoping.inTokenScopedContext(posLinkToken, true) {
            transactor.callReplicaReadOnly { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkScoping.posLinkToken)
                if (dbBrandLink != null) {
                    logger.filteredInfo(dbBrandLink.faire_brand.token) {
                        "Received inventory count update event for brand ${dbBrandLink.faire_brand.token}"
                    }
                    handleBrandLinkInventoryCountUpdate(session, dbBrandLink, posProductOptions)
                }
            }
        }
    }

    @Trace
    private fun handleBrandLinkInventoryCountUpdate(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        posProductOptions: Set<PosProductOptionData>,
    ) {
        if (posProductOptions.isNotEmpty()) {
            logger.filteredInfo(dbBrandLink.faire_brand.token) {
                "Publishing product option inventory instant push for brand ${dbBrandLink.faire_brand.token}"
            }
            jobPublisher.publish(
                PushFaireBrandInventoryForPosOptionsJob(
                    identifierToken = dbBrandLink.token,
                    posProductOptionIds = posProductOptions.mapNotNull { it.id },
                    triggeredBy = INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION,
                ),
            )
        } else {
            logger.filteredInfo(dbBrandLink.faire_brand.token) {
                "Publishing brand inventory instant push for brand ${dbBrandLink.faire_brand.token}"
            }
            jobPublisher.publish(
                FaireBrandInventoryPusherJob(
                    identifierToken = dbBrandLink.faire_brand.token,
                    syncAll = false,
                    triggeredBy = INVENTORY_BULK_UPDATE_EVENT,
                ),
            )
        }
    }

    @Trace
    override fun onPosLocationsDeactivated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posLocationIds: Set<Id<DbPosLocation>>,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken) ?: return@callPrimary
            dbBrandLink.inventorySyncPosLocations.removeIf { it.id in posLocationIds }
        }
    }

    @Trace
    override fun onPosOrderCancelled(posLinkToken: Token<RETAILER_POS_LINK>, posOrderId: Id<DbPosOrder>) {
        transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
            if (dbBrandLink != null) {
                logger.filteredInfo(dbBrandLink.faire_brand.token) {
                    "Received pos order cancelled event for brand ${dbBrandLink.faire_brand.token}"
                }
                if (dbBrandLink.push_orders) {
                    val faireBrandOrderMatchId =
                        FaireBrandOrderMatchQueries.findIdByPosOrderId(session, posOrderId) ?: return@callReplicaReadOnly
                    jobPublisher.publish(CancelSingleFaireBrandOrderJob(dbBrandLink.token, faireBrandOrderMatchId))
                }
            }
        }
    }

    @Trace
    override fun onPosFulfillmentUpdated(posLinkToken: Token<RETAILER_POS_LINK>, posOrderId: Id<DbPosOrder>) {
        transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
            if (dbBrandLink != null) {
                logger.filteredInfo(dbBrandLink.faire_brand.token) {
                    "Received pos fulfillment updated event for brand ${dbBrandLink.faire_brand.token}"
                }
                if (dbBrandLink.push_orders) {
                    jobPublisher.publish(
                        PushSingleFaireBrandOrderFulfillmentJob(
                            identifierToken = dbBrandLink.token,
                            posOrderId = posOrderId,
                        ),
                    )
                }
            }
        }
    }
}
