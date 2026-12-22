package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.api.ApiException.Companion.forbidden
import com.faire.capabilities.CapabilitiesClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.SessionDataProvider
import com.faire.product.OwningBrandCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductOption3dModelWriteSession @Inject internal constructor(
    private val capabilitiesClient: CapabilitiesClient,
    private val owningBrandCache: OwningBrandCache,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun requireBrandTokenForOption(productOptionToken: Token<PRODUCT_OPTION>): Token<BRAND> =
        requireBrandToken { owningBrandCache.getOwningBrandForOption(productOptionToken) }

    private fun requireBrandToken(resourceBrandToken: () -> Token<BRAND>): Token<BRAND> =
        sessionBrandTokenForWrite() ?: resourceBrandToken()

    fun sessionBrandTokenForWrite(): Token<BRAND>? {
        val sessionData = sessionDataProvider.getOrThrow()
        val sessionBrandToken = sessionData.brandOrEditAsBrandToken
        if (sessionBrandToken != null) {
            return sessionBrandToken
        }
        if (!capabilitiesClient.isFaireWorker(sessionData)) {
            throw forbidden()
        }
        return null
    }
}
