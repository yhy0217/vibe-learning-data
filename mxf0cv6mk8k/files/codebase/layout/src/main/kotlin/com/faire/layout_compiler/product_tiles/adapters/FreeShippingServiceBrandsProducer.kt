package com.faire.layout_compiler.product_tiles.adapters

import com.faire.common.mapToSet
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Converts LayoutBrands to proto Brands for use with FreeShippingService.
 */
@Singleton
internal class FreeShippingServiceBrandsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(layoutBrands: List<LayoutBrand>): Set<Brand> {
        return layoutBrands.mapToSet { layoutBrand ->
            Brand(
                token = layoutBrand.token,
                shipsFromCountry = layoutBrand.shipsFromCountry,
                basedIn = layoutBrand.basedInCountry,
            )
        }
    }
}
