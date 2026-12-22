package com.faire.shop_integration.home_resource

import com.faire.api.ApiException.Companion.serverError
import com.faire.api.HomeResourceType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.context.ClientSettingsMementoContext
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.Redacted
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.settings.MultiServiceSettingRegistry
import com.faire.settings.Settings
import com.faire.settings.SettingsMementoFactory
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus
import com.faire.shop_integration.home_resource.IntegrationFrontendReleaseEventConsumer.Companion.SHOPIFY_SALES_CHANNEL_APP_NAME
import com.faire.shop_integration.home_resource.ShopifyAppHomeTemplate.Builder.ActiveReleaseData
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelService
import com.faire.webserver.Template
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import okhttp3.HttpUrl.Companion.toHttpUrl
import com.faire.localization.proto.LocaleKey as LocaleKeyProto

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_HOME)

@Template(HomeResourceType.SHOPIFY_SALES_CHANNEL_APP)
internal class ShopifySalesChannelAppHomeTemplate @Suppress("UNUSED") constructor(
    val cdnUrl: String,
    val jsVersion: String,
    val vendorBundleUrl: String?,
    val envName: String,
    val appPublicKey: String,
    val settingsValues: String,
    val settingsMemento: String,
    val localeKey: LocaleKeyProto,
    val appInstallationStatus: ShopifySalesChannelAppInstallationStatus?,
    val shopifyStoreId: String,
    val impersonation: Boolean = false,
    val impersonationWriteMode: String? = null,
    val impersonationToken: String? = null,
) : ShopifyAppHomeTemplate {
    @Singleton
    class Builder @Inject private constructor(
        private val transactor: Transactor,
        private val configVars: ConfigVars,
        private val env: Env,
        @Redacted private val gson: Gson,
        private val multiServiceSettingRegistry: MultiServiceSettingRegistry,
        private val settings: Settings,
        private val settingsMementoFactory: SettingsMementoFactory,
        private val clientSettingsMementoContext: ActionScoped<ClientSettingsMementoContext>,
        private val sessionDataProvider: SessionDataProvider,
        private val shopifyApiKeyProvider: ShopifyApiKeyProvider,
        private val shopifySalesChannelService: ShopifySalesChannelService,
    ) : ShopifyAppHomeTemplate.Builder<ShopifySalesChannelAppHomeTemplate> {
        override fun build(
            localeKey: LocaleKey,
            storeId: ShopifyStoreId,
            impersonation: Boolean,
            impersonationWriteMode: String?,
            impersonationToken: String?,
        ): ShopifySalesChannelAppHomeTemplate {
            val cdnUrl = configVars.getString(BackendConfigKey.AMAZON_CDN_URL).toHttpUrl().toString()

            val activeReleaseData = transactor.callPrimaryReadOnly { session ->
                val dbActiveRelease = IntegrationFrontendReleaseQueries.findActiveReleaseByApp(
                    session,
                    SHOPIFY_SALES_CHANNEL_APP_NAME,
                )
                if (dbActiveRelease == null) {
                    logger.error("No active frontend release found for app $SHOPIFY_SALES_CHANNEL_APP_NAME")
                    return@callPrimaryReadOnly ActiveReleaseData.NO_ACTIVE_RELEASE
                }
                ActiveReleaseData(jsVersion = dbActiveRelease.jsVersion, vendorBundleUrl = dbActiveRelease.vendorBundleUrl)
            }

            val sessionData = sessionDataProvider.get()
            logger.info(
                message = "Session data in ShopifySalesChannelAppHomeTemplate",
                metadata = mapOf(
                    "merchantId" to storeId.merchantId,
                    "brandToken" to sessionData?.brandToken?.id.toString(),
                ),
            )

            val brandToken = transactor.callPrimaryReadOnly { session ->
                BrandLinkQueries.findActiveBrandTokenByMerchantId(
                    session,
                    storeId.merchantId,
                    PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
                )
            }
            val settingValuesToSerialize = getSettingValuesToSerialize(brandToken)

            val memento = clientSettingsMementoContext.get().value
                ?: throw serverError("error while getting settings for client")
            val settingsMemento = settingsMementoFactory.signMementoForClient(memento).jwt
                ?: throw serverError("error while getting settings for client")

            val (
                appInstallationStatus,
                _,
            ) = shopifySalesChannelService.getBrandAppInstallationStatusAndInboundApplicationToken(storeId)

            return ShopifySalesChannelAppHomeTemplate(
                cdnUrl = cdnUrl,
                jsVersion = activeReleaseData.jsVersion,
                vendorBundleUrl = activeReleaseData.vendorBundleUrl,
                envName = env.name,
                appPublicKey = configVars.getString(shopifyApiKeyProvider.getSalesChannelAppApiKeys().publicKey),
                settingsValues = gson.toJson(settingValuesToSerialize),
                settingsMemento = settingsMemento,
                localeKey = localeKey.toProto(),
                appInstallationStatus = appInstallationStatus,
                shopifyStoreId = storeId.merchantId,
                impersonation = impersonation,
                impersonationWriteMode = impersonationWriteMode,
                impersonationToken = impersonationToken,
            )
        }

        private fun getSettingValuesToSerialize(brandToken: Token<BRAND>?): Map<String, Any?> {
            if (brandToken != null && settings.get(brandToken, ShopIntegrationSetting.SHOPIFY_SETTINGS_SERIALIZATION_FIX_260310)) {
                return multiServiceSettingRegistry.getBrandSettingsValuesToSerialize(
                    brandToken,
                    SerializeToClient.SHOPIFY_SALES_CHANNEL,
                )
            }
            logger.info(
                message = "Skipping brand token override in settings serialization",
                metadata = mapOf(
                    "brandToken" to (brandToken?.id.toString()),
                    "settingsValue" to (
                        brandToken?.let {
                            settings.get(it, ShopIntegrationSetting.SHOPIFY_SETTINGS_SERIALIZATION_FIX_260310)
                        }?.toString() ?: "null"
                        ),
                ),
            )
            return multiServiceSettingRegistry.getSettingsValuesToSerialize(
                sessionDataProvider.get(),
                SerializeToClient.SHOPIFY_SALES_CHANNEL,
            )
        }
    }
}
