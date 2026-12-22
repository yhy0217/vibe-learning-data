package com.faire.product_detail_page.producers

import com.faire.pdp.producers.suggested_orders.ProductPrepacks
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Narrows the Layout replica's prepack load to what the shared product view mapper reads. */
@Singleton
internal class ProductPrepacksProducer @Inject constructor() : Producer {
    @Produces
    fun produces(prepacksData: PrepacksProducer.PrepacksData): ProductPrepacks =
        ProductPrepacks(publishedPrepacks = prepacksData.publishedPrepacks)
}
