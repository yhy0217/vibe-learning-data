package com.faire.product_detail_page.producers

import com.faire.common.toToken
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the page's ships-from country and duty status.
 *
 * This is a graph node rather than a call inside each consumer because resolving it costs a replica read plus a
 * duty classification that fetches product certifications, free-duties state and Insider benefits. Emitting it
 * once means the consumers that need the rendered message and the ones that need the raw duty status agree, and
 * pay for it once per request.
 */
@Singleton
internal class ImportShipmentInfoContextProducer @Inject constructor(
    private val layoutImportShipmentInfoGenerator: LayoutImportShipmentInfoGenerator,
) : Producer {
    @Produces
    fun produces(
        brand: Brand,
        retailer: Retailer?,
        baseProductData: BaseProductProducer.BaseProductData,
    ): ProductPageShipsFromContext {
        return layoutImportShipmentInfoGenerator.getProductPageShipsFromContext(
            retailer = retailer,
            brand = brand,
            productToken = baseProductData.product.token?.toToken(),
        )
    }
}
