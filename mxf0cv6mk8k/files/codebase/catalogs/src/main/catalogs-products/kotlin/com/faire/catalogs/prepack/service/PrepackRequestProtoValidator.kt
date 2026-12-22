package com.faire.catalogs.prepack.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCollection

@TagProductArea(ProductArea.PREPACKS)
internal object PrepackRequestProtoValidator {
    fun validate(prepacks: List<ProductCollection>) {
        if (prepacks.any { it.type != ProductCollection.Type.PREPACK }) {
            throw badRequest("Request should only be used for prepacks")
        }

        if (hasDuplicatePrepacks(prepacks)) {
            throw badRequest("Multiple prepacks cannot have the same style, size run and quantities")
        }

        if (prepacks.any { it.brandToken == null }) {
            throw badRequest("Brand token must be set")
        }
    }

    private fun hasDuplicatePrepacks(collections: List<ProductCollection>): Boolean {
        val distinctProductCollections = collections
            .filter { it.state != ProductCollection.State.DELETED }
            .groupBy { productCollection ->
                productCollection.items.joinToString("-") { it.productOptionToken!! } to
                    productCollection.items.joinToString("-") { it.quantity.toString() }
            }
            .filterValues { it.size > 1 }
        return distinctProductCollections.isNotEmpty()
    }
}
