package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.layout.retailers.country
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class RetailerCountryProducer @Inject constructor() : Producer {
    @Produces
    fun produces(retailer: LayoutRetailer?): Country? = retailer?.country()
}
