package com.faire.layout_compiler.product_tiles.adapters

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Get basedIn values from a list of Brands.
 */
@Singleton
@RunOnRequestThread
class BrandBasedInCountryProducer @Inject constructor() : Producer {
    @Produces
    fun produce(layoutBrands: List<LayoutBrand>): Map<Token<BRAND>, Country?> {
        return layoutBrands.associate { brand ->
            brand.token!!.toToken<BRAND>() to brand.basedInCountry?.let { Country.from(it) }
        }
    }
}
