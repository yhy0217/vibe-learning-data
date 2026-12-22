package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.PrePackSpec
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isSize
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem

internal object PrepackProductCollectionBuilder {
    fun build(product: Product, prePackSpecs: List<PrePackSpec>): List<ProductCollection> =
        prePackSpecs.map { prePackSpec ->
            ProductCollection(
                brandToken = product.brandToken,
                state = prePackSpec.status?.toProductCollectionState() ?: ProductCollection.State.PUBLISHED,
                type = ProductCollection.Type.PREPACK,
                items = prePackSpec.sizesAndQuantities.map { sizeAndQuantity ->
                    val productOption = product.options
                        .single { option ->
                            option.variations.getStyleName() == prePackSpec.styleName &&
                                option.variations
                                    .single { it.isSize() }
                                    .value_
                                    .equals(sizeAndQuantity.sizeValue, ignoreCase = true)
                        }
                    ProductCollectionItem(
                        productOptionToken = productOption.token,
                        productToken = product.token,
                        brandToken = product.brandToken,
                        quantity = sizeAndQuantity.quantity,
                    )
                },
            )
        }
}
