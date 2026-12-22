package com.faire.layout.product_restrictions

import com.faire.address.Country
import com.faire.common.toToken
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.RestrictedProductBrand
import com.faire.restricted_products.RestrictedProductCandidate
import com.faire.restricted_products.RestrictedProductRule

/**
 * Returns a sequence of products with any restricted product filtered out from the original sequence.
 */
fun RestrictedProductRule.removeRestrictedProducts(
    products: Iterable<LayoutProduct>,
    minNumberOfProductsInclusive: Int,
    identifierName: String,
    productBrandsByToken: Map<String, RestrictedProductBrand>,
    includeSalesPausedProducts: Boolean,
): Iterable<LayoutProduct> {
    return removeRestrictedProducts(
        products = products,
        mapper = { it.toRestrictedProductCandidate(includeSalesPausedProducts) },
        minNumberOfProductsInclusive = minNumberOfProductsInclusive,
        identifierName = identifierName,
        productBrandsByToken = productBrandsByToken,
    )
}

fun LayoutProduct.toRestrictedProductCandidate(includeSalesPausedProducts: Boolean): RestrictedProductCandidate {
    val effectiveState = when {
        includeSalesPausedProducts && state == Product.State.SALES_PAUSED -> Product.State.FOR_SALE
        else -> state!!
    }
    return RestrictedProductCandidate(
        productToken = token!!.toToken(),
        brandToken = brandToken!!.toToken(),
        taxonomyTypeToken = taxonomyTypeToken?.toToken(),
        isPreorderable = preorderable == true,
        state = effectiveState,
    )
}

fun LayoutBrand.toRestrictedProductBrand(): RestrictedProductBrand {
    return RestrictedProductBrand(
        brandToken = token!!.toToken(),
        shipsFromCountry = Country.fromIsoCode(shipsFromCountry),
    )
}
