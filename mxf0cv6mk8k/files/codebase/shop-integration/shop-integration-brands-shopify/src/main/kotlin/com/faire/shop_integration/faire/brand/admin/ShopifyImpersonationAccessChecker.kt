package com.faire.shop_integration.faire.brand.admin

import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.CapabilitiesClient.CapabilityResult.HAS_CAPABILITIES
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ShopifyImpersonationAccessChecker @Inject constructor(
    private val settings: Settings,
    private val capabilitiesClient: CapabilitiesClient,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun requireFeatureEnabled() {
        if (!settings.get(ENABLE_SHOPIFY_IMPERSONATION)) {
            throw forbidden()
        }
    }

    fun requireActorToken(): Token<USER> {
        return sessionDataProvider.getOrThrow().actorTokenOrThrow()
    }

    /**
     * Authorizes the mode the caller is asking for rather than either impersonation capability, so a read-only
     * operator cannot elevate a session to read-write.
     */
    fun requireCapabilityForWriteMode(writeMode: WriteMode) {
        val sessionData = sessionDataProvider.getOrThrow()
        capabilitiesClient.hasCapabilitiesOrThrow(
            userToken = sessionData.actorTokenOrThrow(),
            accountUserToken = sessionData.accountUserToken,
            capabilitiesRequired = setOf(ShopifyImpersonateWriteModeResolver.requiredCapability(writeMode)),
        )
    }

    fun requireAccess() {
        requireFeatureEnabled()

        if (hasReadWriteCapability()) {
            return
        }
        val sessionData = sessionDataProvider.getOrThrow()
        capabilitiesClient.hasCapabilitiesOrThrow(
            userToken = sessionData.actorTokenOrThrow(),
            accountUserToken = sessionData.accountUserToken,
            capabilitiesRequired = setOf(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY),
        )
    }

    fun hasReadWriteCapability(): Boolean {
        val sessionData = sessionDataProvider.getOrThrow()
        return capabilitiesClient.hasCapabilities(
            userToken = sessionData.actorTokenOrThrow(),
            accountUserToken = sessionData.accountUserToken,
            capabilitiesRequired = setOf(CapabilityEnum.IMPERSONATE_SHOPIFY_APP),
        ).capabilityResult == HAS_CAPABILITIES
    }

    private fun SessionData.actorTokenOrThrow(): Token<USER> {
        return userToken ?: throw forbidden()
    }
}
