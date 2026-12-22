package com.faire.shop_integration.link.internal

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.BrandsAccess
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.LinkBrandInboundApplicationRequest
import com.faire.retailers.pos.internal.LinkBrandInboundApplicationResponse
import com.faire.retailers.pos.internal.RetailersPosInternalLinkBrandInboundApplicationBlockingServer
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * Used internally by backend to create a link between a brand inbound application and a pos link.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class InternalShopIntegrationLinkBrandInboundApplicationBlockingServer @Inject constructor(
    private val transactor: Transactor,
    private val temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache,
    private val brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory,
) : WebAction, RetailersPosInternalLinkBrandInboundApplicationBlockingServer {

    @BackendAccess
    @BrandsAccess
    @LogRequest
    override fun LinkBrandInboundApplication(
        request: LinkBrandInboundApplicationRequest,
    ): LinkBrandInboundApplicationResponse {
        if (!request.brandInboundApplicationToken.isTokenOf(TokenType.BRAND_INBOUND_APPLICATION)) {
            return LinkBrandInboundApplicationResponse(createdSuccessfully = false)
        }

        val brandInboundApplicationToken = request.brandInboundApplicationToken?.toToken<BRAND_INBOUND_APPLICATION>()!!
        val temporaryPosLinkKey = request.temporaryPosLinkKey
            ?: return LinkBrandInboundApplicationResponse(createdSuccessfully = false)
        val posLinkToken = temporaryPosLinkKeyCache.readCacheValue(temporaryPosLinkKey)
            ?: return LinkBrandInboundApplicationResponse(createdSuccessfully = false)

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = true)
            val dbBrandInboundApplicationLink = brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                applicationToken = brandInboundApplicationToken,
            )
            session.save(dbBrandInboundApplicationLink)
        }

        return LinkBrandInboundApplicationResponse(createdSuccessfully = true)
    }
}
