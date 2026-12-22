package com.faire.shop_integration.link.internal

import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.BrandsAccess
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.RetailersPosInternalValidateTemporaryPosLinkKeyBlockingServer
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyRequest
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.ALREADY_LINKED
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.EMPTY_REQUEST
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.NO_POS_LINK_FOUND
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.VALID
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class InternalRetailerPosValidateTemporaryPosLinkKeyBlockingServer @Inject constructor(
    private val temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache,
    private val transactor: Transactor,
) : WebAction, RetailersPosInternalValidateTemporaryPosLinkKeyBlockingServer {
    @BackendAccess
    @BrandsAccess
    @LogRequest
    override fun ValidateTemporaryPosLinkKey(request: ValidateTemporaryPosLinkKeyRequest):
        ValidateTemporaryPosLinkKeyResponse {
        val tempPosLinkKey = request.temporaryPosLinkKey
            ?: return ValidateTemporaryPosLinkKeyResponse(posLinkKeyVerificationResult = EMPTY_REQUEST)
        val posLinkToken = temporaryPosLinkKeyCache.readCacheValue(tempPosLinkKey)
            ?: return ValidateTemporaryPosLinkKeyResponse(posLinkKeyVerificationResult = NO_POS_LINK_FOUND)
        val linkedApplicationNumber = transactor.callPrimaryReadOnly { session ->
            BrandInboundApplicationLinkQueries.countLinkedByPosLinkToken(session, posLinkToken)
        }
        if (linkedApplicationNumber > 0) {
            return ValidateTemporaryPosLinkKeyResponse(posLinkKeyVerificationResult = ALREADY_LINKED)
        }
        return ValidateTemporaryPosLinkKeyResponse(posLinkKeyVerificationResult = VALID)
    }
}
