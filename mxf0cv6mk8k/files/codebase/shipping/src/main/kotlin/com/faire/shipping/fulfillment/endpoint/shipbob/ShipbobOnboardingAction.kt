package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.BaseDomainProvider
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.oauth2.CSRFTokenWithDataValidationResult
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipping.fulfillment.service.FulfillmentOauthConstants
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentAuthenticationService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobBrandEligibilityChecker
import com.faire.shipping.fulfillment.service.shipbob.ShipbobCSRFTokenStore
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOnboardingService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobWebhookSubscriptionService
import com.faire.shipping.proto.ConfigureShipbobWebhooksResponse
import com.faire.shipping.proto.FulfillmentGetShipbobOauthUrlRequest
import com.faire.shipping.proto.FulfillmentGetShipbobOauthUrlResponse
import com.faire.shipping.proto.FulfillmentVendor
import com.nimbusds.jwt.SignedJWT
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import java.net.HttpURLConnection
import java.net.URLDecoder
import java.util.UUID

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobOnboardingAction @Inject constructor(
    private val env: Env,
    private val sessionDataProvider: SessionDataProvider,
    private val shipbobOnboardingService: ShipbobOnboardingService,
    private val fulfillmentAuthenticationService: FulfillmentAuthenticationService,
    private val shipbobCSRFTokenStore: ShipbobCSRFTokenStore,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val shipbobWebhookSubscriptionService: ShipbobWebhookSubscriptionService,
    private val shipbobBrandEligibilityChecker: ShipbobBrandEligibilityChecker,
) : WebAction {
    private val urlFactory by lazy { urlFactoryBuilderProvider.get().build(viewOnTheWeb = true) }

    @Post(API_PATH)
    @RequestContentType(MediaTypes.APPLICATION_FORM_URLENCODED)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Unauthenticated // This endpoint is called from ShipBob's domain, so there's no user session
    @EndpointPriority(Priority.CRITICAL)
    @Suppress("EndpointBodyShouldExtendMessage", "EndpointShouldReturnMessage") // This endpoint performs a redirect, no message needed
    @DoNotLogRequest
    fun oauthCallback(
        @RequestBody urlEncodedBody: String,
    ): Response<String> {
        val request = parseUrlEncodedFormBody(urlEncodedBody)

        // Obtain state from CSRF token store to validate and get redirect URL
        val csrfData = shipbobCSRFTokenStore.validateCSRFTokenAndReturnStoredData<ShipbobOauthState>(
            identifier = UUID.fromString(request.nonce),
            csrfToken = request.sessionState,
        )
        val state = when (csrfData) {
            is CSRFTokenWithDataValidationResult.ExpiredTokenFailure -> {
                logger.warn(
                    "ShipBob OAuth CSRF token not found in Redis (expired or evicted)",
                    mapOf("nonce" to request.nonce),
                )
                throw badRequest("Invalid or expired CSRF token")
            }
            is CSRFTokenWithDataValidationResult.InvalidTokenFailure -> {
                logger.warn(
                    "ShipBob OAuth CSRF token mismatch — state parameter does not match stored value",
                    mapOf("nonce" to request.nonce),
                )
                throw badRequest("Invalid or expired CSRF token")
            }
            is CSRFTokenWithDataValidationResult.Success -> csrfData.storedData
        }

        if (!state.allowInactiveBrand) {
            shipbobBrandEligibilityChecker.requireActive(state.brandToken)
        }

        val redirectUri = fulfillmentAuthenticationService.getRedirectUri(FulfillmentVendor.SHIPBOB)

        shipbobOnboardingService.handleOauthCallback(
            brandToken = state.brandToken,
            authorizationCode = request.code,
            redirectUri = redirectUri.toString(),
        )

        return Response(
            body = "",
            statusCode = HttpURLConnection.HTTP_MOVED_TEMP,
            headers = Headers.headersOf("Location", state.redirectUrl),
        )
    }

    @Post("/api/v3/shipping/shipbob/get-oauth-url")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequiredCapabilities([])
    @DoNotLogRequest
    fun getOAuthUrl(
        @RequestBody request: FulfillmentGetShipbobOauthUrlRequest,
    ): FulfillmentGetShipbobOauthUrlResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandToken ?: throw forbidden("Must be a brand session")
        // Validate and resolve the redirect URL to ensure it points to a Faire domain
        val redirectURL = validateAndResolveRedirectUrl(request.redirectUrl)
        return getOAuthUrlImpl(
            brandToken = brandToken,
            redirectURL = redirectURL,
            allowInactiveBrand = false,
        )
    }

    @Get("/api/v3/shipping/admin/shipbob/get-oauth-url")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    fun getOAuthUrlAdmin(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
    ): FulfillmentGetShipbobOauthUrlResponse {
        return getOAuthUrlImpl(
            brandToken = brandToken,
            redirectURL = urlFactory.baseUrl().toString(),
            allowInactiveBrand = true,
        )
    }

    @Post("/api/v3/shipping/admin/shipbob/configure-webhooks")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.NORMAL)
    @Suppress("EndpointBodyShouldExtendMessage") // Only uses query params
    @DoNotLogRequest
    fun configureWebhooks(
        @QueryParam("brand_token") brandToken: Token<BRAND>,
    ): ConfigureShipbobWebhooksResponse {
        shipbobWebhookSubscriptionService.configureWebhooksForBrand(brandToken)
        return ConfigureShipbobWebhooksResponse()
    }

    private fun getOAuthUrlImpl(
        brandToken: Token<BRAND>,
        redirectURL: String,
        allowInactiveBrand: Boolean,
    ): FulfillmentGetShipbobOauthUrlResponse {
        if (allowInactiveBrand) {
            shipbobBrandEligibilityChecker.requireExists(brandToken)
        } else {
            shipbobBrandEligibilityChecker.requireActive(brandToken)
        }
        val nonce = UUID.randomUUID() // Identifies the brand when ShipBob redirects back to our OAuth callback
        val state = shipbobCSRFTokenStore.generateCSRFTokenAndStoreData(
            identifier = nonce,
            additionalData = ShipbobOauthState(
                brandToken = brandToken,
                redirectUrl = redirectURL,
                allowInactiveBrand = allowInactiveBrand,
            ),
        )
        val oauthUrl = fulfillmentAuthenticationService.getOauthUrlForVendor(
            state = state,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            nonce = nonce.toString(),
        )

        return FulfillmentGetShipbobOauthUrlResponse(
            oauthUrl = oauthUrl.toString(),
        )
    }

    data class ShipbobOauthForm(
        val code: String,
        val scope: String,
        val sessionState: String,
        val nonce: String,
    )

    data class ShipbobOauthState(
        val brandToken: Token<BRAND>,
        val redirectUrl: String,
        val allowInactiveBrand: Boolean = false,
    )

    /**
     * Decodes the URL-encoded form body provided to [oauthCallbackPost] into a [ShipbobOauthForm].
     *
     * Misk doesn't have an unmarshaller for `application/x-www-form-urlencoded` bodies, so we have to do this manually.
     */
    private fun parseUrlEncodedFormBody(body: String): ShipbobOauthForm {
        val params = mutableMapOf<String, String>()
        val pairs = body.split("&")

        for (pair in pairs) {
            val equalIndex = pair.indexOf("=")
            if (equalIndex >= 0) {
                val key = URLDecoder.decode(pair.substring(0, equalIndex), "UTF-8")
                val value = URLDecoder.decode(pair.substring(equalIndex + 1), "UTF-8")
                params[key] = value
            }
        }

        val idToken = SignedJWT.parse(params["id_token"] ?: throw badRequest("Missing 'id_token' parameter"))
        val nonceClaim = idToken.jwtClaimsSet.getStringClaim("nonce") ?: throw badRequest("Missing 'nonce' claim in 'id_token'")

        return ShipbobOauthForm(
            code = params["code"] ?: throw badRequest("Missing 'code' parameter"),
            scope = params["scope"] ?: throw badRequest("Missing 'scope' parameter"),
            sessionState = params["state"] ?: throw badRequest("Missing 'state' parameter"),
            nonce = nonceClaim,
        )
    }

    /**
     * Validates that the provided redirect URL resolves to a Faire-owned domain.
     *
     * - If [redirectUrl] is null, returns the default base URL
     * - Relative URLs are resolved against the base URL
     * - Only URLs pointing to valid Faire domains are allowed
     */
    private fun validateAndResolveRedirectUrl(redirectUrl: String?): String {
        val baseUrl = urlFactory.baseUrl()
        val resolved = baseUrl.resolve(redirectUrl ?: "/")
        if (resolved == null || !BaseDomainProvider.isValidFaireDomain(env, resolved.host)) {
            throw badRequest("Invalid redirect URL: must be a Faire domain")
        }
        return resolved.toString()
    }

    companion object {
        internal const val API_PATH = FulfillmentOauthConstants.SHIPBOB_OAUTH_CALLBACK_PATH
    }
}
