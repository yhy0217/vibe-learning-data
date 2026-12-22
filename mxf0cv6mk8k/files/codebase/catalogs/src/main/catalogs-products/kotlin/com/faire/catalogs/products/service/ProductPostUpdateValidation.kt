@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.core.cache.WireResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate

internal object ProductPostUpdateValidation {
    fun toBrandProductUpdate(wireResult: WireResult<Product>): BrandProductUpdate {
        val product = when (wireResult) {
            is WireResult.DynamoLocalized -> wireResult.nonLocalized
            is WireResult.Wired -> wireResult.message
        }
        return product.toBrandProductUpdate()
    }
}
