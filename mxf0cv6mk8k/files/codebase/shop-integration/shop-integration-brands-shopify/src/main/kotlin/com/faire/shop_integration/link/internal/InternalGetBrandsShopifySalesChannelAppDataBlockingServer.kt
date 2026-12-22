package com.faire.shop_integration.link.internal

import com.faire.api.common.isTokenOf
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.GetBrandsShopifySalesChannelAppDataRequest
import com.faire.retailers.pos.internal.GetBrandsShopifySalesChannelAppDataResponse
import com.faire.retailers.pos.internal.GetBrandsShopifySalesChannelAppDataResponse.BrandShopifySalesChannelAppData
import com.faire.retailers.pos.internal.RetailersPosInternalGetBrandsShopifySalesChannelAppDataBlockingServer
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class InternalGetBrandsShopifySalesChannelAppDataBlockingServer @Inject constructor(
    private val transactor: Transactor,
) : WebAction, RetailersPosInternalGetBrandsShopifySalesChannelAppDataBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetBrandsShopifySalesChannelAppData(
        request: GetBrandsShopifySalesChannelAppDataRequest,
    ): GetBrandsShopifySalesChannelAppDataResponse {
        if (request.brandTokens.any { !it.isTokenOf(TokenType.BRAND) }) {
            throw BadRequestException("there are invalid brand tokens")
        }

        val brandTokens = request.brandTokens.map { it.toToken<BRAND>() }
        if (brandTokens.isEmpty()) throw BadRequestException("brand tokens required")

        val hasOrderSyncEnabledByBrandToken = transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.faireBrandHasOrderSyncEnabledInShopifySalesChannelAppBatch(
                session = session,
                brandTokens = brandTokens,
            )
        }

        return GetBrandsShopifySalesChannelAppDataResponse(
            shopifySalesChannelAppDataForBrands = brandTokens.associate { brandToken ->
                brandToken.id to BrandShopifySalesChannelAppData(
                    isIntegratedWithBrandShopifySalesChannelApp = brandToken in hasOrderSyncEnabledByBrandToken,
                    hasPushOrdersEnabled = hasOrderSyncEnabledByBrandToken[brandToken] == true,
                )
            },
        )
    }
}
