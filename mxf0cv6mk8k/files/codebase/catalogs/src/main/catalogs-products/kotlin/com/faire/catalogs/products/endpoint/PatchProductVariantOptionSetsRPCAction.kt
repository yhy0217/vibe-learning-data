package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.external.service.ExternalMakersProductHelper
import com.faire.catalogs.proto.CatalogsRPCServicePatchProductVariantOptionSetsBlockingServer
import com.faire.catalogs.proto.PatchProductVariantOptionSetsRequest
import com.faire.catalogs.proto.PatchProductVariantOptionSetsResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toJodaCurrencyUnit
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
internal class PatchProductVariantOptionSetsRPCAction @Inject constructor(
    private val externalMakersProductHelper: ExternalMakersProductHelper,
) : WebAction, CatalogsRPCServicePatchProductVariantOptionSetsBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    override fun PatchProductVariantOptionSets(
        request: PatchProductVariantOptionSetsRequest,
    ): PatchProductVariantOptionSetsResponse {
        val productToken =
            requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) { "productToken" }
        val brandToken =
            requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) { "brandToken" }
        val brandCatalogCurrency =
            requireRequestNotNull(request.brandCatalogCurrency?.toJodaCurrencyUnit()) { "brandCatalogCurrency" }
        val productVariationMap = requireRequestNotNull(request.productVariationMap) { "productVariationMap" }
        val localeKey = requireRequestNotNull(request.localeKey?.let { LocaleKey.fromProto(it) }) { "localeKey" }

        externalMakersProductHelper.patchProductVariantOptionSets(
            productToken = productToken,
            brandToken = brandToken,
            brandCatalogCurrency = brandCatalogCurrency,
            newProductVariationMap = productVariationMap,
            localeKey = localeKey,
        )
        return PatchProductVariantOptionSetsResponse()
    }
}
