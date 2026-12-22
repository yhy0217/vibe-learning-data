package com.faire.catalogs.products.api

import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.proto.data.Product

interface InSessionProductUpdater {
    fun updateProductInSessionInternal(
        session: WriteSession,
        updateProductRequest: ProductUpdate,
        source: ProductCreationSource,
    ): Product
}
