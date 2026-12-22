package com.faire.layout.actions

import com.faire.app.AppHeaders.MobileAppOS
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.LayoutProductPromoMessagesSettings.ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727
import com.faire.layout.shipments.LayoutShippingAddressResolver
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_promo_messages.ProductPromoMessagesResponseFetcher
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val logger = Logger.getLogger(ProductArea.BRAND_PROMOS)

@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
@OpenForTesting
internal class GetProductPromoMessagesAction @Inject constructor(
    private val productPromoMessagesResponseFetcher: ProductPromoMessagesResponseFetcher,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val shippingAddressResolver: LayoutShippingAddressResolver,
    private val originatingClientRequestOverrides: OriginatingClientRequestOverrides,
) : WebAction {

    @Get("/api/v3/layout/product-promo-messages/{product_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(priority = Priority.CRITICAL)
    @MonitorLatency
    fun apiGetProductPromoMessages(
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @QueryParam("option_token") optionToken: Token<PRODUCT_OPTION>? = null,
    ): ProductPromoMessagesResponse {
        logger.debug(
            messageSupplier = { "Handling product promo messages request" },
            metadataSupplier = { mapOf("productToken" to productToken.id) },
        )

        val sessionData = sessionDataProvider.get()
        if (sessionData == null || !settings.get(sessionData, ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727)) {
            return ProductPromoMessagesResponse()
        }

        return fetchWithMemoizedInputs(productToken, optionToken)
    }

    /**
     * The same response [apiGetProductPromoMessages] serves, without the client-facing rollout gate.
     *
     * [ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727] selects which clients read this endpoint from Layout, so it
     * cannot also select a shadow-read population: turning it on for one would flip the other. Shadow reads are
     * sampled by the monolith's own setting instead, and reach this path. Leaving the gate in would make every
     * shadow read compare an empty response against the monolith's and diff on every field.
     *
     * A non-null [appOs] replaces the ambient App-OS so the web-only flag uses the originating client's platform.
     * Empty or unrecognized values clear the header and identify a web request.
     */
    fun fetchForBackendCaller(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>? = null,
        appOs: String? = null,
    ): ProductPromoMessagesResponse {
        val recognizedAppOs = appOs?.let { supplied ->
            MobileAppOS.entries.firstOrNull { it.appOsName.equals(supplied, ignoreCase = true) }?.appOsName.orEmpty()
        }
        return originatingClientRequestOverrides.withOverrides(appOs = recognizedAppOs) {
            fetchWithMemoizedInputs(productToken, optionToken)
        }
    }

    private fun fetchWithMemoizedInputs(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>?,
    ): ProductPromoMessagesResponse {
        return shippingAddressResolver.withMemoizedDefaultAddresses {
            productPromoMessagesResponseFetcher.fetch(productToken, optionToken)
        }
    }
}
