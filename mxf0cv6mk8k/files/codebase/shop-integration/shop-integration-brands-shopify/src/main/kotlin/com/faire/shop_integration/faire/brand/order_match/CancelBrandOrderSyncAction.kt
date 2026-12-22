package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.BrandOrderMatchDetailsResponse
import com.faire.shop_integration.CancelBrandOrderSyncRequest
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class CancelBrandOrderSyncAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val brandOrderMatchDetailsService: BrandOrderMatchDetailsService,
) : WebAction {

    @Post("$API_BRAND_PATH/orders/sync/cancel")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun handleRequest(
        @RequestBody request: CancelBrandOrderSyncRequest,
    ): BrandOrderMatchDetailsResponse {
        brandLinkManager.verifyStateIsLinked()

        if (request.brand_order_tokens_map.isEmpty()) {
            throw BadRequestException("brand_order_tokens_map is required")
        }

        return BrandOrderMatchDetailsResponse(
            brand_order_match_details_map = cancelOrderSync(request.brand_order_tokens_map),
        )
    }

    private fun cancelOrderSync(
        tokensMap: Map<String, BrandOrderMatchDetail.SyncState>,
    ): Map<String, BrandOrderMatchDetail> {
        return transactor.callPrimary { session ->
            FaireBrandOrderMatchQueries.findByBrandOrderTokens(
                session,
                tokensMap.keys.map { it.toToken() },
                linkScoping.brandLinkId,
            ).map { dbBrandOrderMatch ->
                val brandOrderToken = dbBrandOrderMatch.brand_order.token
                if (!BrandOrderMatchSyncStateMachine.isCancellable(session, dbBrandOrderMatch)) {
                    val uiSyncState = tokensMap.getValue(brandOrderToken.id)
                    val errorMsg = "Can't cancel order sync for $brandOrderToken: " +
                        getUncancellableError(uiSyncState, dbBrandOrderMatch.sync_state)
                    logger.warn { errorMsg }
                    throw BadRequestException(errorMsg)
                }

                dbBrandOrderMatch.syncStateManager.cancel()
                session.save(dbBrandOrderMatch)

                brandOrderMatchDetailsService.buildBrandOrderMatchDetail(
                    session,
                    brandOrderToken.id,
                    dbBrandOrderMatch,
                )
            }.associateBy { it.brand_order_token!! }
        }
    }

    private fun getUncancellableError(
        uiSyncState: BrandOrderMatchDetail.SyncState,
        currentDbSyncState: DbFaireBrandOrderMatch.SyncState,
    ): String {
        if (uiSyncState == BrandOrderMatchDetail.SyncState.PENDING &&
            currentDbSyncState == DbFaireBrandOrderMatch.SyncState.CREATE_PERSISTED
        ) {
            // Order was likely in CREATE_MAYBE_FAILED when UI requested this and after that we pulled order from Shopify
            // causing transition to CREATE_PERSISTED
            return "Order was successfully pushed in the background between page load and now"
        } else if (uiSyncState == BrandOrderMatchDetail.SyncState.FAILED &&
            currentDbSyncState == DbFaireBrandOrderMatch.SyncState.PRE_SEND
        ) {
            return "Order might have been pushed to shopify between page load and now, still waiting for a response"
        } else if (uiSyncState == BrandOrderMatchDetail.SyncState.FAILED &&
            currentDbSyncState == DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
        ) {
            return "Order was pushed to shopify between page load and now, still waiting for a response"
        }

        return "invalid state -- order in $currentDbSyncState state can not be cancelled"
    }
}
