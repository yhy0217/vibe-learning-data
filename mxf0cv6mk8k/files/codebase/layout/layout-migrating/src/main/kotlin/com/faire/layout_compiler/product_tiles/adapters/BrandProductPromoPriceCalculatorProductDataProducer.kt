package com.faire.layout_compiler.product_tiles.adapters

import com.faire.brand.promos.ProductData
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class BrandProductPromoPriceCalculatorProductDataProducer @Inject constructor() : Producer {
    @Produces
    fun produce(@InitialProducts products: List<LayoutProduct>): Set<ProductData> {
        return products.mapToSet { product ->
            ProductData(
                productToken = product.token!!.toToken(),
                brandToken = product.brandToken!!.toToken(),
                // We don't currently care about tester prices when producing promo prices
                testerPrice = moneyOf(0L, USD),
            )
        }
    }
}
