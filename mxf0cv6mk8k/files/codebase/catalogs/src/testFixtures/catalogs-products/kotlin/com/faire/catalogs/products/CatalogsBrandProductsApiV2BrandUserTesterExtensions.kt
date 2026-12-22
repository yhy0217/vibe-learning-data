package com.faire.catalogs.products

import com.faire.catalogs.products.endpoint.GetBrandProductForEditorAction
import com.faire.catalogs.products.endpoint.GetProductCertificationsAction
import com.faire.catalogs.products.endpoint.ReplaceProductCertificationsAction
import com.faire.catalogs.products.geo_restrictions.endpoint.GetProductGeoRestrictionsAction
import com.faire.catalogs.products.geo_restrictions.endpoint.UpdateProductGeoRestrictionsAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.proto.languages.Language
import com.faire.proto.products.GetBrandProductResponse
import com.faire.proto.products.GetProductCertificationsResponse
import com.faire.proto.products.GetProductGeoRestrictionsResponse
import com.faire.proto.products.ReplaceProductCertificationsRequest
import com.faire.proto.products.ReplaceProductCertificationsResponse
import com.faire.proto.products.UpdateProductGeoRestrictionsRequest
import com.faire.proto.products.UpdateProductGeoRestrictionsResponse

internal fun BrandUserTester.getBrandProductResponse(
    productToken: Token<PRODUCT>,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): GetBrandProductResponse {
    return action<GetBrandProductForEditorAction>().getProduct(
        productToken = productToken.id,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    )
}

internal fun BrandUserTester.getProductCertifications(
    brandToken: Token<TokenType.BRAND>,
    productToken: Token<PRODUCT>,
): GetProductCertificationsResponse {
    return action<GetProductCertificationsAction>().getProductCertifications(
        brandTokenString = brandToken.id,
        productTokenString = productToken.id,
    )
}

internal fun BrandUserTester.replaceProductCertifications(
    brandToken: Token<TokenType.BRAND>,
    productToken: Token<PRODUCT>,
    request: ReplaceProductCertificationsRequest,
): ReplaceProductCertificationsResponse {
    return action<ReplaceProductCertificationsAction>().replaceProductCertifications(
        brandToken = brandToken.id,
        productToken = productToken.id,
        request = request,
    )
}

internal fun BrandUserTester.getProductGeoRestrictions(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
): GetProductGeoRestrictionsResponse {
    return action<GetProductGeoRestrictionsAction>().getProductGeoRestrictions(
        brandToken = brandToken,
        productToken = productToken,
    )
}

internal fun AnonymousUserTester.getProductGeoRestrictions(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
): GetProductGeoRestrictionsResponse {
    return action<GetProductGeoRestrictionsAction>().getProductGeoRestrictions(
        brandToken = brandToken,
        productToken = productToken,
    )
}

internal fun BrandUserTester.updateProductGeoRestrictions(
    request: UpdateProductGeoRestrictionsRequest,
): UpdateProductGeoRestrictionsResponse {
    val productToken = requireNotNull(request.productToken) {
        "Product token must be provided in request"
    }
    return action<UpdateProductGeoRestrictionsAction>().updateProductGeoRestrictions(
        brandToken = brandToken.toToken(),
        productToken = productToken.toToken(),
        request = request,
    )
}

internal fun AnonymousUserTester.updateProductGeoRestrictions(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    request: UpdateProductGeoRestrictionsRequest,
): UpdateProductGeoRestrictionsResponse {
    return action<UpdateProductGeoRestrictionsAction>().updateProductGeoRestrictions(
        brandToken = brandToken,
        productToken = productToken,
        request = request,
    )
}
