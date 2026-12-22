package com.faire.product_detail_page.producers

import com.faire.common.toToken
import com.faire.enrichment.products.AutoSwatchProduct
import com.faire.enrichment.products.EnrichmentProductOption
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class ProductToAutoSwatchProductProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        product: Product,
    ): List<AutoSwatchProduct> {
        return listOf(
            AutoSwatchProduct(
                token = product.token!!.toToken(),
                taxonomyTypeToken = product.taxonomyType?.token?.toToken(),
                lifecycleState = product.lifecycleState!!,
                variationMap = product.variationMap,
                options = product.options
                    .filter { it.lifecycleState == PUBLISHED }
                    .map { option ->
                        EnrichmentProductOption(
                            token = option.token!!.toToken(),
                            variations = option.variations,
                            image = option.images.firstOrNull(),
                        )
                    },
            ),
        )
    }
}
