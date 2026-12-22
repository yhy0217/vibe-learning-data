@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate

internal object UnchangedLifecycleStateUpdateClassifier {
    fun onlySetsCurrentLifecycleState(
        productUpdate: BrandProductUpdate,
        currentLifecycleState: Product.LifecycleState,
    ): Boolean {
        val updatePaths = productUpdate.updateMask?.paths.orEmpty()
        return updatePaths == listOf(BrandProductUpdate::lifecycleState.name) &&
            productUpdate.lifecycleState == currentLifecycleState
    }
}
