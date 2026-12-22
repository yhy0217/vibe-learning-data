package com.faire.layout_compiler.product_tiles.adapters

import com.faire.layout.toRetailerProto
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Converts LayoutRetailer to proto Retailer for use with FreeShippingService.
 *
 * The field mapping itself lives in `com.faire.layout.toRetailerProto`, alongside the inverse
 * `LayoutRetailer.fromRetailer`, so that Layout has a single `LayoutRetailer` -> `Retailer` implementation. This
 * producer keeps only the null-guard that its own consumers rely on; the conversion is total.
 *
 * Every [Retailer] field a `FreeShippingRule` reads MUST be mapped in `toRetailerProto`; see its "First-order free
 * shipping" note for why an unmapped field fails silently rather than loudly.
 */
@Singleton
internal class FreeShippingServiceRetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produce(layoutRetailer: LayoutRetailer?): Retailer? {
        layoutRetailer ?: return null

        // PromoCodeRetailer.fromRetailer() requires these fields to be non-null
        if (layoutRetailer.token == null ||
            layoutRetailer.createdAtMillis == null ||
            layoutRetailer.countryCode == null
        ) {
            return null
        }

        return layoutRetailer.toRetailerProto()
    }
}
