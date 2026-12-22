package com.faire.carts.replication

import com.faire.carts.v2.CartPrepackStructure
import com.faire.catalogs.prepack.ProductCollectionEvent

internal object CartPrepackStructureMapper {
    fun fromEvent(event: ProductCollectionEvent): CartPrepackStructure {
        return CartPrepackStructure(
            token = event.token,
            brandToken = event.brandToken,
            state = event.state,
            prepackStructure = event.description,
            hasPreorders = event.extraDataForCatalogSync?.hasPreorders,
            items = (event.prepackItems + event.inactivePrepackItems).map { item ->
                CartPrepackStructure.Item(
                    token = item.token,
                    productOptionToken = item.productOptionToken,
                    productToken = item.productToken,
                    quantityPerPack = item.quantity,
                )
            },
        )
    }
}
