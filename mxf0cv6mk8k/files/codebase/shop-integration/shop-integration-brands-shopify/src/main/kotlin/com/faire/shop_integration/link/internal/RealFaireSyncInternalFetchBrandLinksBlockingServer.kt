package com.faire.shop_integration.link.internal

import com.faire.api.common.toValidatedToken
import com.faire.common.TokenType.BRAND
import com.faire.common.runIf
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.FaireSyncInternalFetchBrandLinksRequest
import com.faire.retailers.pos.internal.FaireSyncInternalFetchBrandLinksResponse
import com.faire.retailers.pos.internal.RetailersPosInternalFetchBrandPosLinksBlockingServer
import com.faire.shop_integration.PosLink
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class RealFaireSyncInternalFetchBrandLinksBlockingServer @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandLinkManager: BrandLinkManager,
) : WebAction, RetailersPosInternalFetchBrandPosLinksBlockingServer {
    @Authenticated(services = ["backend", "backend-worker", "crm", "crm-worker"])
    @LogRequest
    override fun FetchBrandPosLinks(
        request: FaireSyncInternalFetchBrandLinksRequest,
    ): FaireSyncInternalFetchBrandLinksResponse {
        val brandToken = requireNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "No brandToken supplied"
        }

        val requestedTypes = request.requestTypes.toSet()
        val posLinks: List<PosLink> = linkScoping.inFaireBrandScope(brandToken, false) {
            brandLinkManager.getAllPosLinks()
                .runIf(requestedTypes.isNotEmpty()) {
                    filter { it.posType in requestedTypes }
                }
        }

        return FaireSyncInternalFetchBrandLinksResponse(posLinks)
    }
}
