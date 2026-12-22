package com.faire.product_detail_page.producers

import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShippingSectionHeaderTextProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(retailer: Retailer?, brand: Brand): String {
        val isInternational = retailer?.country?.let { it != brand.shipsFromCountry } ?: false
        return if (isInternational) {
            stringTranslator.get("pdp.shipping_and_policies.section_header_text.international")
        } else {
            stringTranslator.get("pdp.shipping_and_policies.section_header_text.default")
        }
    }
}
