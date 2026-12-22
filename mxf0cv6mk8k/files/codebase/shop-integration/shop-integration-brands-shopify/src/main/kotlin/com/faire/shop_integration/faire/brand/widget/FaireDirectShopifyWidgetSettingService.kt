package com.faire.shop_integration.faire.brand.widget

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.RetailerPosTypeEnum
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireDirectShopifyWidgetSettingService @Inject internal constructor(
    private val transactor: Transactor,
    private val dbFaireDirectShopifyWidgetSettingFactory: DbFaireDirectShopifyWidgetSetting.Factory,
) {
    fun createOrUpdateFaireDirectShopifyWidgetSettings(
        brandToken: Token<TokenType.BRAND>,
        appProxyEnabled: Boolean,
    ) {
        transactor.callPrimary { session ->
            val brandLinkToken = findActiveBrandLinkToken(session, brandToken)
            val dbFaireDirectShopifyWidgetSetting = FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
                session = session,
                brandLinkToken = brandLinkToken,
            )

            if (dbFaireDirectShopifyWidgetSetting == null) {
                dbFaireDirectShopifyWidgetSettingFactory.create(
                    session = session,
                    brandLinkToken = brandLinkToken,
                    appProxyEnabled = appProxyEnabled,
                )
            } else {
                dbFaireDirectShopifyWidgetSetting.appProxyEnabled = appProxyEnabled
                session.update(dbFaireDirectShopifyWidgetSetting)
            }
        }
    }

    fun enableConfigurableWholesaleStorefront(brandToken: Token<TokenType.BRAND>) {
        transactor.callPrimary { session ->
            val brandLinkToken = findActiveBrandLinkToken(session, brandToken)
            val dbFaireDirectShopifyWidgetSetting = FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
                session = session,
                brandLinkToken = brandLinkToken,
            ) ?: dbFaireDirectShopifyWidgetSettingFactory.create(
                session = session,
                brandLinkToken = brandLinkToken,
                appProxyEnabled = false,
            )

            if (!dbFaireDirectShopifyWidgetSetting.configurableWholesaleStorefrontEnabled) {
                dbFaireDirectShopifyWidgetSetting.configurableWholesaleStorefrontEnabled = true
                session.update(dbFaireDirectShopifyWidgetSetting)
            }
        }
    }

    fun hideWholesaleStorefrontProxyPage(brandToken: Token<TokenType.BRAND>) {
        transactor.callPrimary { session ->
            val brandLinkToken = findActiveBrandLinkToken(session, brandToken)
            val dbWidgetSetting = FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
                session = session,
                brandLinkToken = brandLinkToken,
            )

            if (dbWidgetSetting?.configurableWholesaleStorefrontEnabled == true) {
                dbWidgetSetting.configurableWholesaleStorefrontEnabled = false
                session.update(dbWidgetSetting)
            }
        }
    }

    fun getAppProxyEnabledSetting(
        brandToken: Token<TokenType.BRAND>,
    ): Boolean? {
        return transactor.callReplicaReadOnly { session ->
            val brandLinkToken = findActiveBrandLinkToken(session, brandToken)
            FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
                session = session,
                brandLinkToken = brandLinkToken,
            )?.appProxyEnabled
        }
    }

    fun isAppProxyAvailableByMerchantId(
        merchantId: String,
        previewBrandToken: String?,
        configurableWholesaleStorefront: Boolean,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findLinkedBrandLinkByMerchantId(
                session = session,
                posType = RetailerPosTypeEnum.RetailerPosType.SHOPIFY,
                posSource = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
                merchantId = merchantId,
            )
                ?: throw notFound(message = "No active brand link found for merchant id $merchantId")

            val dbSetting = FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
                session = session,
                brandLinkToken = dbBrandLink.token,
            )
            val isEnabled = if (configurableWholesaleStorefront) {
                dbSetting?.configurableWholesaleStorefrontEnabled == true
            } else {
                dbSetting?.appProxyEnabled == true
            }

            isEnabled || previewBrandToken == dbBrandLink.faire_brand.token.id
        }
    }

    private fun findActiveBrandLinkToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): Token<TokenType.RETAILER_POS_BRAND_LINK> {
        return BrandLinkQueries.findActiveByBrandToken(session, brandToken)?.token
            ?: throw notFound(message = "No active brand link found for brand token: $brandToken")
    }
}
