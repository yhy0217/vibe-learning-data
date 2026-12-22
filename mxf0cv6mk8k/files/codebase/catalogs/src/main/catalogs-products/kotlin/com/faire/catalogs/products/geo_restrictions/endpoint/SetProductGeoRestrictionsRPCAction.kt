package com.faire.catalogs.products.geo_restrictions.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.catalogs.products.service.ProductGeoRestrictionsRequestValidator
import com.faire.catalogs.proto.CatalogsRPCServiceSetProductGeoRestrictionsBlockingServer
import com.faire.catalogs.proto.SetProductGeoRestrictionsRequest
import com.faire.catalogs.proto.SetProductGeoRestrictionsResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class SetProductGeoRestrictionsRPCAction @Inject constructor(
    private val productGeoRestrictionsService: ProductGeoRestrictionsService,
) : WebAction, CatalogsRPCServiceSetProductGeoRestrictionsBlockingServer {
    @BackendAccess
    @LogRequest
    override fun SetProductGeoRestrictions(
        request: SetProductGeoRestrictionsRequest,
    ): SetProductGeoRestrictionsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        ProductGeoRestrictionsRequestValidator.validate(request.geoRestrictions)

        val stored = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = request.geoRestrictions,
        )
        return SetProductGeoRestrictionsResponse(geoRestrictions = stored)
    }
}
