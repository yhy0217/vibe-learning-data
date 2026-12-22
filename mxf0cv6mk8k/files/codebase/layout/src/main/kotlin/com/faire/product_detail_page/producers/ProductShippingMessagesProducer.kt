package com.faire.product_detail_page.producers

import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the international shipping and duties messages for the page's info texts.
 *
 * `isGeneratingInfoText = true` is what separates this info-text caller from the other product-page callers of
 * [LayoutImportShipmentInfoGenerator.getShippingAndDutiesMessages], and it changes which messages come back rather
 * than just how they are worded. It stays explicit instead of relying on the parameter's default.
 */
@Singleton
internal class ProductShippingMessagesProducer @Inject constructor(
    private val layoutImportShipmentInfoGenerator: LayoutImportShipmentInfoGenerator,
) : Producer {
    @Produces
    fun produces(retailer: Retailer?, brand: Brand): List<InformationMessage> {
        return layoutImportShipmentInfoGenerator.getShippingAndDutiesMessages(
            retailer = retailer,
            brand = brand,
            isGeneratingInfoText = true,
        )
    }
}
