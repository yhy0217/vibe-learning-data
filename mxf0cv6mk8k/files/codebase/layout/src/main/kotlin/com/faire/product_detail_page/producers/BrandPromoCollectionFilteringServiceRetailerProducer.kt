package com.faire.product_detail_page.producers

import com.faire.brand.promos.BrandPromoCollectionFilteringServiceRetailer
import com.faire.brand.promos.toBrandPromoCollectionFilteringServiceRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPromoCollectionFilteringServiceRetailerProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(retailer: LayoutRetailer?): BrandPromoCollectionFilteringServiceRetailer? {
        return retailer?.toBrandPromoCollectionFilteringServiceRetailer()
    }
}
