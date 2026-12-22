package com.faire.layout.actions

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialLayoutCompiler
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetFaireSourceCheckoutInterstitialRequest
import com.faire.proto.data.GetFaireSourceCheckoutInterstitialResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Endpoint for the Faire Source checkout interstitial.
 *
 * Displays product recommendations anchored to the retailer's current cart contents, shown between checkout steps.
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceCheckoutInterstitialAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val layoutCompiler: FaireSourceCheckoutInterstitialLayoutCompiler,
) : WebAction {

    @Get("/api/v3/layout/faire-source/checkout-interstitial")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    fun getFaireSourceCheckoutInterstitial(
        @QueryParam("checkoutBrandToken") checkoutBrandToken: Token<BRAND>?,
    ): GetFaireSourceCheckoutInterstitialResponse {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
            ?: return GetFaireSourceCheckoutInterstitialResponse()

        val viewLayout = layoutCompiler.getSDUIPage(
            identifier = retailerToken.id,
            request = GetFaireSourceCheckoutInterstitialRequest(checkoutBrandToken = checkoutBrandToken?.id),
        )

        return GetFaireSourceCheckoutInterstitialResponse(
            viewLayout = viewLayout,
        )
    }
}
