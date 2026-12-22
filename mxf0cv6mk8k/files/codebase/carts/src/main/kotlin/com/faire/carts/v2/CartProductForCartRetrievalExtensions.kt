package com.faire.carts.v2

import com.faire.address.GeoConstraints
import com.faire.brand.promos.ProductData

internal fun CartProductForCartRetrieval.toProductData(): ProductData {
    return ProductData(
        brandToken = brandToken,
        productToken = token,
        testerPrice = testerPrices.firstOrNull { testerPrice ->
            testerPrice.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT
        }?.testerPrice,
    )
}
