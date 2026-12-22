package com.faire.catalogs.test.product

import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.product.PrePackProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection

fun PrePackProductBuilder.build(
    brandUser: BrandUserTester,
    otherVariations: Map<String, String> = mapOf(),
): Pair<Product, ProductCollection> {
    val (product, collection) = buildProtoOnly(brandUser.getBrandToken(), otherVariations)
    val updatedProduct = brandUser.getProduct(product.token!!)
    return updatedProduct to brandUser.createOrUpdatePrepack(collection)
}
