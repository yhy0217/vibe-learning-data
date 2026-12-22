package com.faire.product_detail_page.producers

import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromContext
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the ships-from message and duty status for the page.
 *
 * Takes the already-resolved [ProductPageShipsFromContext] rather than resolving it here, so the duty
 * classification behind it runs once per request no matter how many consumers need it.
 */
@Singleton
internal class ImportShipmentInfoProducer @Inject constructor(
    private val layoutImportShipmentInfoGenerator: LayoutImportShipmentInfoGenerator,
) : Producer {
    @Produces
    fun produces(
        shipsFromContext: ProductPageShipsFromContext,
        baseProductData: BaseProductProducer.BaseProductData,
    ): ProductPageShipsFromInfo {
        return layoutImportShipmentInfoGenerator.generateForProductPage(
            context = shipsFromContext,
            madeInCountry = baseProductData.productMadeIn,
        )
    }
}
