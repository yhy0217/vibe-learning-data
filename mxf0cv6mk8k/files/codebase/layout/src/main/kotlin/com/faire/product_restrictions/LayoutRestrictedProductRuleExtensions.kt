package com.faire.product_restrictions

import com.faire.address.Country
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.RestrictedProductBrand
import com.faire.restricted_products.RestrictedProductCandidate
import com.faire.restricted_products.RestrictedProductContext
import com.faire.restricted_products.RestrictedProductRule

/**
 * Returns a sequence of products with any restricted product filtered out from the original sequence.
 */
fun RestrictedProductRule.removeRestrictedProducts(
    products: Iterable<LayoutProduct>,
    minNumberOfProductsInclusive: Int,
    identifierName: String,
    productBrandsByToken: Map<String, RestrictedProductBrand>,
): Iterable<LayoutProduct> {
    return removeRestrictedProducts(
        products,
        LayoutProduct::toRestrictedProductCandidate,
        minNumberOfProductsInclusive,
        identifierName,
        productBrandsByToken,
    )
}

fun LayoutProduct.toRestrictedProductCandidate(): RestrictedProductCandidate {
    return RestrictedProductCandidate(
        productToken = token!!.toToken(),
        brandToken = brandToken!!.toToken(),
        taxonomyTypeToken = taxonomyTypeToken?.toToken(),
        isPreorderable = preorderable == true,
        state = state ?: Product.State.SALES_PAUSED,
    )
}

fun LayoutBrand.toRestrictedProductBrand(): RestrictedProductBrand {
    return RestrictedProductBrand(
        brandToken = token!!.toToken(),
        shipsFromCountry = Country.fromIsoCode(shipsFromCountry),
    )
}

fun SessionData.toRestrictedProductContext(
    userEmailAddress: String?,
    identityConfirmed: Boolean,
): RestrictedProductContext {
    return RestrictedProductContext(
        isAdmin = isAdmin,
        isEmployee = isEmployee,
        isIdentityConfirmed = identityConfirmed,
        emailAddress = userEmailAddress,
        retailerToken = retailerToken,
        brandToken = brandToken,
        isRobotUser = isRobot,
        isLoggedOutSession = isLoggedOut,
        editingAsBrandToken = editingAsBrandToken,
    )
}
