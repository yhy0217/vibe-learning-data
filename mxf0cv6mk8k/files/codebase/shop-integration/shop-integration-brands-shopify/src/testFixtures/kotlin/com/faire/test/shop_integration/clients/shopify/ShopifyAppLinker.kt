package com.faire.test.shop_integration.clients.shopify

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.pos.shopify.OAuthMetricRecorder
import com.faire.shop_integration.pos.shopify.ShopifyAccessTokenExchanger
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.test.shop_integration.brands_shopify.BrandsShopifyActionDelegates
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_TEST_USER_TOKEN = "u_token".toToken<USER>()

/**
 * A helper class for testing Shopify apps
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
class ShopifyAppLinker @Inject internal constructor(
    private val shopifyBrandOAuthService: ShopifyBrandOAuthService,
    private val shopifyAccessTokenExchanger: ShopifyAccessTokenExchanger,
    private val brandsShopifyActionDelegates: BrandsShopifyActionDelegates,
    private val shopifyApiKeyProvider: ShopifyApiKeyProvider,
    private val clock: TestClock,
    private val oAuthMetricRecorderFactory: OAuthMetricRecorder.Factory,
    private val transactor: Transactor,
) {
    fun findSalesChannelPosLinkState(shopifyStoreId: ShopifyStoreId): PosLinkState? {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, shopifyStoreId)?.linkState
        }
    }

    fun installSalesChannelApp(
        shopifyStoreId: String,
        accessCode: String = ShopifyAppTestDefaults.DEFAULT_FAKE_ACCESS_TOKEN,
        expiringAccessToken: Boolean = false,
    ): String {
        val offlineAccessToken = shopifyAccessTokenExchanger.exchangeOfflineAccessToken(
            shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            accessCode = accessCode,
            apiKeys = shopifyApiKeyProvider.getSalesChannelAppApiKeys(),
            oAuthMetricRecorder = oAuthMetricRecorderFactory.createForExternalApp(SHOPIFY_SALES_CHANNEL_APP),
            expiring = expiringAccessToken,
        )
        val linkingData = LinkingData(
            source = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
            merchantId = shopifyStoreId,
            accessToken = offlineAccessToken.accessToken,
            accessTokenExpiresAt = offlineAccessToken.accessTokenExpiresAt,
            accessRefreshToken = offlineAccessToken.refreshToken,
            accessRefreshTokenExpiresAt = offlineAccessToken.refreshTokenExpiresAt,
            abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
            appInstalledAt = clock.currentInstant(),
        )
        shopifyBrandOAuthService.installShopifySalesChannelApp(
            shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            linkingData = linkingData,
        )
        return offlineAccessToken.accessToken
    }

    fun linkToShopifySaleChannelApp(
        brandToken: Token<BRAND>,
        shopifyStoreId: String,
        userToken: Token<USER> = DEFAULT_TEST_USER_TOKEN,
    ): Token<RETAILER_POS_LINK> {
        return brandsShopifyActionDelegates.linkShopifyApp(
            brandToken = brandToken,
            shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            userToken = userToken,
        ).posLinkToken!!.toToken()
    }
}
