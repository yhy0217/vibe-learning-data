package com.faire.shop_integration.shopify_sales_channel.oauth

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.common.OperationalDoc
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority.CRITICAL
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncMigrationStageHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.link.brand.ShopifySalesChannelLinkCapabilitiesResolver
import com.faire.shop_integration.pos.shopify.OAuthMetricRecorder
import com.faire.shop_integration.pos.shopify.ShopifyAccessTokenExchanger
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.pos.shopify.ShopifyOAuthSource
import com.faire.shop_integration.pos.shopify.ShopifyOAuthUrlBuilder
import com.faire.shop_integration.pos.shopify.ShopifySignatureValidator
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.ShopifyExpiringTokenDebugLogger
import com.faire.shop_integration.web.WebConstants.SHOPIFY_API_URL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.exceptions.requireRequest
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okhttp3.HttpUrl
import java.net.HttpURLConnection

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

private const val IOS_RETURN_STORE_ID_QUERY_PARAM = "shopifyStoreId"
private const val IOS_RETURN_ERROR_QUERY_PARAM = "error"
private const val IOS_RETURN_ACCESS_DENIED = "access_denied"

@OperationalDoc(
    purpose = """
        Handles Shopify's OAuth callback for the Faire Sales Channel app. Verifies the Shopify HMAC and CSRF state,
        exchanges the access code for an access token, then links the shop's POS link (or relinks it on
        reauthorization) and redirects the merchant back into the app in the Shopify admin. When the request carries
        the `shopify_ios_install` marker cookie set by `ios-install-start` or the legacy `source=ios` OAuth state, it
        redirects to the brand portal Shopify integrations page instead and clears the marker cookie if present.
    """,
    failureImpact = """
        The brand's install or reauthorization does not complete, so the Faire POS link is not created or updated and
        the merchant is shown an error. An invalid CSRF state redirects the merchant to the brand portal to retry.
        Safe to retry by restarting the install. Failures are recorded in the OAuth failure metrics.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetShopifySalesChannelAppOAuthResultAction @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val secretConfigVars: SecretConfigVars,
    private val shopifyBrandOAuthService: ShopifyBrandOAuthService,
    private val shopifySalesChannelLinkCapabilitiesResolver: ShopifySalesChannelLinkCapabilitiesResolver,
    private val shopifyAccessTokenExchanger: ShopifyAccessTokenExchanger,
    private val shopifySignatureValidator: ShopifySignatureValidator,
    private val shopifyOAuthUrlBuilder: ShopifyOAuthUrlBuilder,
    private val shopifyApiKeyProvider: ShopifyApiKeyProvider,
    private val clock: Clock,
    oAuthMetricRecorderFactory: OAuthMetricRecorder.Factory,
    private val productAutoCreationAndStatusSyncMigrationStageHelper:
    ProductAutoCreationAndStatusSyncMigrationStageHelper,
    private val transactor: Transactor,
    private val settings: Settings,
    private val env: Env,
) : WebAction {
    private val defaultOAuthMetricRecorder = oAuthMetricRecorderFactory.createForExternalApp(SHOPIFY_SALES_CHANNEL_APP)
    private val iosOAuthMetricRecorder = oAuthMetricRecorderFactory.createForExternalApp(
        app = SHOPIFY_SALES_CHANNEL_APP,
        source = ShopifyOAuthSource.IOS,
    )

    @Get("$SHOPIFY_API_URL_PATH/oauth-result")
    @ResponseContentType(MediaTypes.TEXT_HTML)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @EndpointPriority(CRITICAL)
    @Unauthenticated
    fun getOAuthResult(
        @QueryParam("code") accessCode: String?,
        @QueryParam("hmac") hmac: String?,
        @QueryParam("host") host: String?,
        @QueryParam("shop") shopUrl: String?,
        @QueryParam("state") state: String?,
        @QueryParam("timestamp") timestamp: Long?,
    ): Response<String> {
        val hasIosInstallCookie = hasIosInstallCookie()
        val isIosRequest = hasIosInstallCookie || isIosState(shopUrl, state)
        val oAuthMetricRecorder = if (isIosRequest) iosOAuthMetricRecorder else defaultOAuthMetricRecorder
        oAuthMetricRecorder.recordOAuthTotalMetric()

        if (accessCode == null) {
            val declineStoreId = if (isIosRequest) parseStoreIdOrNull(shopUrl) else null
            if (declineStoreId != null && state != null && hmac != null && validateSignature(hmac).isValid) {
                return declineIosOAuth(
                    shopifyStoreId = declineStoreId,
                    state = state,
                    oAuthMetricRecorder = oAuthMetricRecorder,
                    clearIosInstallCookie = hasIosInstallCookie,
                )
            }
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_ACCESS_CODE)
            throw BadRequestException("No code")
        }
        if (hmac == null) {
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_HMAC)
            throw BadRequestException("No hmac")
        }
        if (host == null) {
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_HOST)
            throw BadRequestException("No host")
        }
        if (shopUrl == null) {
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_SHOP_URL)
            throw BadRequestException("No shop")
        }
        if (state == null) {
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_STATE)
            throw BadRequestException("No state")
        }
        if (timestamp == null) {
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.NO_TIMESTAMP)
            throw BadRequestException("No timestamp")
        }

        val shopifyStoreId = ShopifyStoreId.fromShopUrl(shopUrl)
        val signatureValidationResult = validateSignature(hmac)
        requireRequest(signatureValidationResult.isValid) {
            val computedSignature = signatureValidationResult.computedSignature
            logger.warn("Failed to validate signature [receivedSignature=$hmac] [computedSignature=$computedSignature]")
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.INVALID_HMAC)
            return@requireRequest "Failed to validate hmac"
        }

        val appInstalledAt = clock.currentInstant()
        val oAuthState = try {
            shopifyBrandOAuthService.validateState(shopifyStoreId, state, oAuthMetricRecorder)
        } catch (e: ShopifySalesChannelOAuthBadRequestException) {
            if (e.errorCode != ShopifySalesChannelOAuthErrorCode.SHOPIFY_OAUTH_CSRF_VALIDATION_FAILED) throw e
            logger.warn(
                e,
                "Shopify sales channel OAuth CSRF validation failed [shopUrl=$shopUrl] [state=$state]",
            )
            return seeOther(buildRecoveryUrl(), clearIosInstallCookie = hasIosInstallCookie)
        }
        val isIos = oAuthState.source == ShopifyOAuthSource.IOS || hasIosInstallCookie
        val expiringTokensEnabled = settings.get(shopifyStoreId.merchantId, ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120)
        val offlineAccessToken = try {
            shopifyAccessTokenExchanger.exchangeOfflineAccessToken(
                shopifyStoreId = shopifyStoreId,
                accessCode = accessCode,
                apiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys(),
                oAuthMetricRecorder = oAuthMetricRecorder,
                expiring = expiringTokensEnabled,
            )
        } catch (e: BadRequestException) {
            if (!isIos) throw e
            logger.warn(e, "Shopify iOS OAuth access token exchange failed [shopUrl=$shopUrl]")
            return seeOther(buildRecoveryUrl(), clearIosInstallCookie = hasIosInstallCookie)
        }

        ShopifyExpiringTokenDebugLogger.log(
            "brandOAuthCallbackTokenExchanged",
            mapOf(
                "app" to "BRAND",
                "merchantId" to shopifyStoreId.merchantId,
                "shopQueryParam" to shopUrl,
                "expiringRequested" to false,
                "isIos" to isIos,
            ),
        )
        val linkingData = LinkingData(
            source = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = shopifyStoreId.merchantId,
            accessToken = offlineAccessToken.accessToken,
            accessTokenExpiresAt = if (expiringTokensEnabled) offlineAccessToken.accessTokenExpiresAt else null,
            accessRefreshToken = if (expiringTokensEnabled) offlineAccessToken.refreshToken else null,
            accessRefreshTokenExpiresAt = if (expiringTokensEnabled) offlineAccessToken.refreshTokenExpiresAt else null,
            abilities = shopifySalesChannelLinkCapabilitiesResolver.resolve(
                shopifyStoreId = shopifyStoreId,
                grantedScopes = offlineAccessToken.grantedScopes,
            ),
            appInstalledAt = appInstalledAt,
        )

        val redirectUrl = if (isIos) {
            shopifyBrandOAuthService.installShopifySalesChannelApp(shopifyStoreId, linkingData)
            buildIosReturnUrl(IOS_RETURN_STORE_ID_QUERY_PARAM, shopifyStoreId.merchantId)
        } else {
            maybeHandleOAuthResultForExistingBrandReauthorizingApp(shopifyStoreId, linkingData)
                ?: run {
                    shopifyBrandOAuthService.installShopifySalesChannelApp(shopifyStoreId, linkingData)
                    shopifyOAuthUrlBuilder.getShopifyAdminSalesChannelAppUrl(shopifyStoreId)
                }
        }

        oAuthMetricRecorder.recordOAuthSuccessMetric()
        return seeOther(redirectUrl, clearIosInstallCookie = hasIosInstallCookie)
    }

    private fun hasIosInstallCookie(): Boolean {
        val cookies = actionScopedRequestInformation.getIfInScope()?.cookies.orEmpty()
        return ShopifyIosInstallCookie.hasInstallCookie(cookies)
    }

    private fun isIosState(shopUrl: String?, state: String?): Boolean {
        if (state == null) return false

        val shopifyStoreId = parseStoreIdOrNull(shopUrl) ?: return false

        return try {
            shopifyBrandOAuthService.isIosState(shopifyStoreId, state)
        } catch (e: Exception) {
            logger.warn(e, "Failed to peek Shopify OAuth state source [shopUrl=$shopUrl]")
            false
        }
    }

    private fun parseStoreIdOrNull(shopUrl: String?): ShopifyStoreId? {
        if (shopUrl == null) return null

        return try {
            ShopifyStoreId.fromShopUrl(shopUrl)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun validateSignature(hmac: String): ShopifySignatureValidator.Result {
        val apiPrivateKey = shopifyApiKeyProvider.getSalesChannelAppApiKeys().privateKey
        return shopifySignatureValidator.validateSignature(
            signature = hmac,
            secretKey = secretConfigVars.getSecretWithFallback(
                apiPrivateKey,
                apiPrivateKey.fallbackConfigKey,
            ).unsafelyDecode(),
            decodedQueryParams = actionScopedRequestInformation.getOrThrow().decodedQueryParams,
        )
    }

    private fun declineIosOAuth(
        shopifyStoreId: ShopifyStoreId,
        state: String,
        oAuthMetricRecorder: OAuthMetricRecorder,
        clearIosInstallCookie: Boolean,
    ): Response<String> {
        try {
            shopifyBrandOAuthService.validateState(shopifyStoreId, state, oAuthMetricRecorder)
        } catch (e: ShopifySalesChannelOAuthBadRequestException) {
            logger.warn(e, "Shopify iOS OAuth decline had an invalid state [shopUrl=${shopifyStoreId.shopUrl}]")
            return seeOther(buildRecoveryUrl(), clearIosInstallCookie = clearIosInstallCookie)
        }
        oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.CONSENT_DECLINED)
        return seeOther(
            url = buildIosReturnUrl(IOS_RETURN_ERROR_QUERY_PARAM, IOS_RETURN_ACCESS_DENIED),
            clearIosInstallCookie = clearIosInstallCookie,
        )
    }

    private fun buildRecoveryUrl(): HttpUrl {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).brandPortalShopifyIntegrations()
    }

    private fun buildIosReturnUrl(queryParam: String, value: String): HttpUrl {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).brandPortalShopifyIntegrations(queryParam, value)
    }

    private fun seeOther(url: HttpUrl, clearIosInstallCookie: Boolean): Response<String> {
        val headers = if (clearIosInstallCookie) {
            Headers.headersOf(
                "Location",
                url.toString(),
                "Set-Cookie",
                ShopifyIosInstallCookie.createClearCookieHeader(env),
            )
        } else {
            Headers.headersOf("Location", url.toString())
        }
        return Response(
            body = "",
            statusCode = HttpURLConnection.HTTP_SEE_OTHER,
            headers = headers,
        )
    }

    private fun maybeHandleOAuthResultForExistingBrandReauthorizingApp(
        shopifyStoreId: ShopifyStoreId,
        linkingData: LinkingData,
    ): HttpUrl? {
        val brandToken = getBrandTokenForExistingBrandReauthorization(shopifyStoreId) ?: return null
        val redirectPath = productAutoCreationAndStatusSyncMigrationStageHelper
            .getRedirectPathIfExistingBrandEligibleForMigration(brandToken) ?: return null

        shopifyBrandOAuthService.maybeRelinkPosLink(shopifyStoreId, linkingData)
        productAutoCreationAndStatusSyncMigrationStageHelper.setCompletionStageToPublishingReauthorizationFinished(
            brandToken = brandToken,
        )

        return shopifyOAuthUrlBuilder.getShopifyAdminSalesChannelAppMigrationReviewPublishingUrl(
            shopifyStoreId,
            redirectPath,
        )
    }

    private fun getBrandTokenForExistingBrandReauthorization(shopifyStoreId: ShopifyStoreId): Token<BRAND>? {
        return transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findLinkedBrandLinkForLinkedPosLinkByMerchantId(
                session = session,
                posType = SHOPIFY,
                posSource = SHOPIFY_SALES_CHANNEL_BRAND,
                merchantId = shopifyStoreId.merchantId,
            )?.faire_brand?.token
        }
    }
}
