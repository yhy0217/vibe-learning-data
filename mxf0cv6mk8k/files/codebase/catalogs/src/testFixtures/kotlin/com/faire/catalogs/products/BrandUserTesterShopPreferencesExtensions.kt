package com.faire.catalogs.products

import com.faire.brand.getShopPreferences
import com.faire.brand.updateShopPreferences
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.proto.data.ShopPreferences

fun BrandUserTester.updateShopPreferences(shopPreferences: ShopPreferences) {
    serviceEventFixture.updateShopPreferences(
        brandToken = getBrandToken(),
        productImageTags = shopPreferences.productImageTags,
        hidePreorderableProducts = shopPreferences.hidePreorderableProducts == true,
        useCustomProductSort = shopPreferences.useCustomProductSort == true,
    )
}

fun BrandUserTester.getShopPreferences(): ShopPreferences {
    val shopPreferences = serviceEventFixture.getShopPreferences(getBrandToken())
    return ShopPreferences(
        brandToken = getBrandToken().id,
        productImageTags = shopPreferences.productImageTags,
        hidePreorderableProducts = shopPreferences.hidePreorderableProducts,
        useCustomProductSort = shopPreferences.useCustomProductSort,
    )
}
