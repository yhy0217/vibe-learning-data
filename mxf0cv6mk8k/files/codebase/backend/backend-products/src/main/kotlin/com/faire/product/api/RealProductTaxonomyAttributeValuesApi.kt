package com.faire.product.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.ProductTaxonomyAttributesAndValuesResponse
import com.faire.taxonomy.TaxonomyUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductTaxonomyAttributeValuesApi @Inject constructor(
    private val taxonomyUtils: TaxonomyUtils,
) : ProductTaxonomyAttributeValuesApi {
    override fun getProductTaxonomyAttributesAndValues(
        productToken: Token<PRODUCT>,
    ): ProductTaxonomyAttributesAndValuesResponse {
        return ProductTaxonomyAttributesAndValuesResponse(
            taxonomyUtils.getTaxonomyAttributesAndValuesForProduct(productToken),
        )
    }
}
