package com.faire.product_detail_page.producers

import com.faire.layout.toRetailerProto
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Supplies the monolith [Retailer] to the ported PDP producers, which are typed on [Retailer] rather than on
 * Layout's own [LayoutRetailer].
 *
 * The [Retailer] twin of [LayoutBrandToBrandProducer], and it exists for the same reason: Producers V3 derives
 * graph edges from parameter types, so a graph that only produces [LayoutRetailer] cannot satisfy a producer
 * declaring `retailer: Retailer?`. Converting once here keeps those ports literal code moves and confines the
 * field gaps to `com.faire.layout.toRetailerProto`, whose KDoc records them.
 *
 * Deliberately *not* a copy of [com.faire.layout_compiler.product_tiles.adapters.FreeShippingServiceRetailerProducer],
 * which converts the same two types for a different graph. That one additionally returns null when `token`,
 * `createdAtMillis`, or `countryCode` is absent, because `PromoCodeRetailer.fromRetailer()` requires them. The PDP
 * has no such requirement, so applying those guards here would return null — and silently degrade every
 * retailer-dependent section — for retailers the monolith serves normally. The conversion itself is total; the
 * only guard this needs is the null passthrough its own consumers already expect.
 */
@Singleton
internal class LayoutRetailerToRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produces(layoutRetailer: LayoutRetailer?): Retailer? {
        return layoutRetailer?.toRetailerProto()
    }
}
