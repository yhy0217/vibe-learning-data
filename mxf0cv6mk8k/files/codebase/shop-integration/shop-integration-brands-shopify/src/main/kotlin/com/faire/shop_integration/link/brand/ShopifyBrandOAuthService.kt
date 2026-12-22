package com.faire.shop_integration.link.brand

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.oauth2.CSRFTokenWithDataValidationResult
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.settings.Settings
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.pos.shopify.OAuthMetricRecorder
import com.faire.shop_integration.pos.shopify.ShopifyCSRFTokenStore
import com.faire.shop_integration.pos.shopify.ShopifyOAuthSource
import com.faire.shop_integration.pos.shopify.ShopifyOAuthUrlBuilder
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelPosLinkResolver
import com.faire.shop_integration.shopify_sales_channel.oauth.ShopifySalesChannelOAuthBadRequestException
import com.faire.shop_integration.shopify_sales_channel.oauth.ShopifySalesChannelOAuthErrorCode
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinkLifecycleManager
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer.IntegrationType
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.webhook.CreateShopifyWebhookJob
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhooks
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyBrandOAuthService @Inject internal constructor(
    private val shopifyCSRFTokenStore: ShopifyCSRFTokenStore,
    private val shopifyOAuthUrlBuilder: ShopifyOAuthUrlBuilder,
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val posLinkLifecycleManager: PosLinkLifecycleManager,
    private val dbIntegrationPosLinkPointerFactory: DbIntegrationPosLinkPointer.Factory,
    private val brandInboundApplicationLinkManager: BrandInboundApplicationLinkManager,
    private val settings: Settings,
    private val shopifySalesChannelLinkCapabilitiesResolver: ShopifySalesChannelLinkCapabilitiesResolver,
) {
    fun getShopifySalesChannelOAuthUrl(shopifyStoreId: ShopifyStoreId, source: ShopifyOAuthSource? = null): HttpUrl {
        val csrfToken = shopifyCSRFTokenStore.generateCSRFTokenAndStoreShopifyData(
            identifier = shopifyStoreId,
            data = OAuthState(source),
            brandToken = null,
        )

        return shopifyOAuthUrlBuilder.buildForSalesChannelApp(shopifyStoreId, csrfToken)
    }

    fun validateState(
        shopifyStoreId: ShopifyStoreId,
        state: String,
        oAuthMetricRecorder: OAuthMetricRecorder,
    ): OAuthState {
        val csrfValidation = try {
            shopifyCSRFTokenStore.validateCSRFTokenAndReturnShopifyData<OAuthState>(shopifyStoreId, state)
        } catch (e: Exception) {
            oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.INVALID_CSRF_TOKEN)
            throw ShopifySalesChannelOAuthBadRequestException(
                errorCode = ShopifySalesChannelOAuthErrorCode.SHOPIFY_OAUTH_CSRF_VALIDATION_FAILED,
                message = "CSRF token is invalid",
                cause = e,
            )
        }

        return when (csrfValidation) {
            is CSRFTokenWithDataValidationResult.InvalidTokenFailure -> {
                oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.INVALID_CSRF_TOKEN)
                throw ShopifySalesChannelOAuthBadRequestException(
                    errorCode = ShopifySalesChannelOAuthErrorCode.SHOPIFY_OAUTH_CSRF_VALIDATION_FAILED,
                    message = "CSRF token is invalid",
                )
            }
            is CSRFTokenWithDataValidationResult.ExpiredTokenFailure -> {
                oAuthMetricRecorder.recordOAuthFailureMetric(OAuthMetricRecorder.FailureReason.EXPIRED_CSRF_TOKEN)
                throw ShopifySalesChannelOAuthBadRequestException(
                    errorCode = ShopifySalesChannelOAuthErrorCode.SHOPIFY_OAUTH_CSRF_VALIDATION_FAILED,
                    message = "CSRF token is expired or does not exist",
                )
            }
            is CSRFTokenWithDataValidationResult.Success<OAuthState> -> {
                logger.info(
                    "Shopify CSRF token consumed",
                    mapOf(
                        "shopUrl" to shopifyStoreId.shopUrl,
                        "csrfToken" to state,
                    ),
                )
                csrfValidation.storedData
            }
        }
    }

    fun isIosState(shopifyStoreId: ShopifyStoreId, state: String): Boolean {
        return shopifyCSRFTokenStore.peekShopifyData<OAuthState>(shopifyStoreId, state)?.source == ShopifyOAuthSource.IOS
    }

    fun installShopifySalesChannelApp(
        shopifyStoreId: ShopifyStoreId,
        linkingData: LinkingData,
    ) {
        val merchantId = shopifyStoreId.merchantId
        transactor.callPrimary { session ->
            val dbPointerPosLink = ShopifySalesChannelPosLinkResolver.findPointerPosLink(session, shopifyStoreId)

            // Case 1: merchant already known. Relink the resolved row, not the pointer's, which may be UNLINKED.
            if (dbPointerPosLink != null) {
                val dbTargetPosLink = ShopifySalesChannelPosLinkResolver.resolvePosLinkForPointer(session, shopifyStoreId, dbPointerPosLink)
                maybeRelinkPosLink(session, dbTargetPosLink, linkingData)
                // The inbound application link may sit on either row, so clear both.
                setOf(dbTargetPosLink.token, dbPointerPosLink.token).forEach { posLinkToken ->
                    brandInboundApplicationLinkManager.unlinkBrandInboundApplicationLinkIfExists(session, posLinkToken)
                }
                subscribeToShopifySalesChannelAppUninstallWebhook(dbTargetPosLink.token)
                return@callPrimary
            }

            val dbExistingLatestPosLink = ShopifySalesChannelPosLinkQueries.findLatestByStoreId(session, shopifyStoreId)

            // Case 2: no pointer yet. Reinstalls used to create duplicate rows, so adopt the latest one as the
            // pointer to serve that existing data rather than adding another.
            val posLinkToken = if (dbExistingLatestPosLink != null) {
                dbIntegrationPosLinkPointerFactory.create(
                    session = session,
                    merchantId = merchantId,
                    dbPosLink = dbExistingLatestPosLink,
                    integrationType = IntegrationType.SHOPIFY_BRAND,
                )
                maybeRelinkPosLink(session, dbExistingLatestPosLink, linkingData)
                brandInboundApplicationLinkManager.unlinkBrandInboundApplicationLinkIfExists(
                    session = session,
                    posLinkToken = dbExistingLatestPosLink.token,
                )
                dbExistingLatestPosLink.token
            } else {
                // Case 3: unknown merchant. Create the pos link and the pointer naming it.
                val dbNewPosLink = posLinkLifecycleManager.createLink(
                    session = session,
                    posType = SHOPIFY,
                    linkingData = linkingData,
                )
                dbIntegrationPosLinkPointerFactory.create(
                    session = session,
                    merchantId = merchantId,
                    dbPosLink = dbNewPosLink,
                    integrationType = IntegrationType.SHOPIFY_BRAND,
                )
                dbNewPosLink.token
            }

            subscribeToShopifySalesChannelAppUninstallWebhook(posLinkToken)

            return@callPrimary
        }
    }

    fun isShopifySalesChannelAppInstalled(shopifyStoreId: ShopifyStoreId): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.activePosLinkExists(session, shopifyStoreId)
        }
    }

    fun getDefaultShopifySalesChannelLinkCapabilities(): Set<LinkCapability> {
        return shopifySalesChannelLinkCapabilitiesResolver.getRequestedCapabilities()
    }

    fun maybeRelinkPosLink(shopifyStoreId: ShopifyStoreId, linkingData: LinkingData) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findLinkedBrandLinkByMerchantId(
                session = session,
                posType = SHOPIFY,
                posSource = SHOPIFY_SALES_CHANNEL_BRAND,
                merchantId = shopifyStoreId.merchantId,
            ) ?: throw badRequest("No integration pos link for shopifyStoreId $shopifyStoreId")

            maybeRelinkPosLink(
                session = session,
                dbExistingPosLink = dbBrandLink.pos_link,
                linkingData = linkingData,
            )
        }
    }

    private fun maybeRelinkPosLink(session: WriteSession, dbExistingPosLink: DbPosLink, linkingData: LinkingData) {
        if (dbExistingPosLink.linkState == PosLinkState.UNLINKED
            || dbExistingPosLink.accessTokenOrNull() != linkingData.accessToken
            || dbExistingPosLink.getAbilities() != linkingData.abilities
            // with expiring tokens we will just always relink. When baking in this setting we can remove this entire if statement
            || settings.get(linkingData.merchantId, ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120)
        ) {
            posLinkLifecycleManager.relink(
                session = session,
                dbPosLink = dbExistingPosLink,
                linkingData = linkingData,
            )
        }
    }

    private fun subscribeToShopifySalesChannelAppUninstallWebhook(posLinkToken: Token<RETAILER_POS_LINK>) {
        jobPublisher.publish(
            CreateShopifyWebhookJob(
                identifierToken = posLinkToken,
                eventTopics = listOf(ShopifyWebhooks.SHOPIFY_APP_UNINSTALL_WEBHOOK),
                integrationSource = SHOPIFY_SALES_CHANNEL_BRAND,
            ),
        )
    }

    data class OAuthState(val source: ShopifyOAuthSource? = null)
}
