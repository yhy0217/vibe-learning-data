package com.faire.product_detail_page.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class ProductProducer @Inject constructor() : Producer {
    @Produces
    fun produces(productData: EnhancedProductProducer.EnhancedProductData): Product = productData.product
}
