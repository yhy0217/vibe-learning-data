package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shop_integration.converters.ShopifyBrandOrderConverterUtils.TestOrderConstants.TEST_ORDER_TOKEN
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.PRE_SEND
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.brand.ShopifyBrandOrderMatchChecker
import com.faire.shop_integration.syncpos.shopify.brand.ShopifyBrandOrderMatchChecker.Companion.MINUTES_TO_LOOK_BACK_BY
import jakarta.inject.Inject
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

internal abstract class ShopifyDbOrderEntityMatchChecker<DB_ORDER_ENTITY> : ShopifyBrandOrderMatchChecker<DB_ORDER_ENTITY> {
    @Inject
    private lateinit var transactor: Transactor

    /** Find the DbFaireBrandOrderMatch by the linked DbOrderEntity, or null if it doesn't exist */
    protected abstract fun findOrderMatchByDbOrderEntityOrNull(
        session: WriteSession,
        dbOrderEntity: DB_ORDER_ENTITY,
    ): DbFaireBrandOrderMatch?

    /**
     * For the dbFaireBrandOrderMatch that represents the link between the Shopify order and Faire BrandOrder,
     * set the state as CREATE_PERSISTED and set the order on the match
     */
    protected abstract fun setMatchCreatePersisted(
        session: WriteSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
        dbOrderEntity: DB_ORDER_ENTITY,
    )

    override fun checkForMatchesAndMaybeLink(
        session: WriteSession,
        posLinkId: Id<DbPosLink>,
        dbOrderEntity: DB_ORDER_ENTITY,
        brandOrderToken: Token<BRAND_ORDER>,
        externalId: String,
        externalCreatedAt: Instant,
    ) {
        if (brandOrderToken == TEST_ORDER_TOKEN) return

        val orderMatchForPosOrder = findOrderMatchByDbOrderEntityOrNull(session, dbOrderEntity)
        if (orderMatchForPosOrder != null) {
            if (orderMatchForPosOrder.brand_order.token != brandOrderToken) {
                logger.error {
                    "Brand Order token on Pos Order $externalId is $brandOrderToken, " +
                        "Order Match expected ${orderMatchForPosOrder.brand_order.token}"
                }
            }
            return
        }

        val orderMatchForBrandOrder = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
            session = session,
            posLinkId = posLinkId,
            brandOrderToken = brandOrderToken,
        )
        when {
            orderMatchForBrandOrder == null -> return
            orderMatchForBrandOrder.sync_state == PRE_SEND || orderMatchForBrandOrder.sync_state == CREATE_MAYBE_FAILED -> {
                // we didn't know if the order was created
                orderMatchForBrandOrder.syncStateManager.createSucceeded(externalCreatedAt)
                setMatchCreatePersisted(session, orderMatchForBrandOrder, dbOrderEntity)
            }
            orderMatchForBrandOrder.sync_state == CREATE_SUCCEEDED -> {
                // we knew the order was created but persistence failed last time
                setMatchCreatePersisted(session, orderMatchForBrandOrder, dbOrderEntity)
            }
            else -> logger.info {
                // This should be alerted on, as it means we are creating duplicate orders in shopify
                "OrderMatch already exists for token $brandOrderToken in state ${orderMatchForBrandOrder.sync_state}!"
            }
        }
    }

    override fun markRemainingAsFailed(
        posLinkId: Id<DbPosLink>,
        downloadTime: Instant,
    ) {
        transactor.callPrimary { session ->
            val failThreshold = downloadTime.minus(MINUTES_TO_LOOK_BACK_BY)
            val matchesToMarkCreateFailed = FaireBrandOrderMatchQueries.findPreSendOrMaybeFailedBeforeFailThreshold(
                session = session,
                posLinkId = posLinkId,
                failThreshold = failThreshold,
            )

            for (orderMatch in matchesToMarkCreateFailed) {
                orderMatch.syncStateManager.createFailed()
            }
        }
    }
}
