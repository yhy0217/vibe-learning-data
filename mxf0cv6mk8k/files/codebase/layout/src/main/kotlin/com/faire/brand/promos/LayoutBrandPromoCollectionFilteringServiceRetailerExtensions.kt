package com.faire.brand.promos

import com.faire.common.toToken
import com.faire.layout.retailers.country
import com.faire.layout.retailers.currency
import com.faire.layout.retailers.hasActiveInsiderMembership
import com.faire.proto.layout.LayoutRetailer

internal fun LayoutRetailer.toBrandPromoCollectionFilteringServiceRetailer():
    BrandPromoCollectionFilteringServiceRetailer {
    return BrandPromoCollectionFilteringServiceRetailer(
        token = this.token!!.toToken(),
        country = this.country(),
        currency = this.currency(),
        isInsiderRetailer = this.hasActiveInsiderMembership(),
    )
}
