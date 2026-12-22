package com.faire.layout_compiler.product_tiles.adapters

import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class LeanProductTilesWithBrandsFromProductTileDataProducer @Inject constructor() : Producer {
    @Produces
    fun produce(productTileDataWithBrands: ProductTileDataWithBrands): LeanProductTilesWithBrands {
        return productTileDataWithBrands.toLeanProductTilesWithBrands()
    }
}
