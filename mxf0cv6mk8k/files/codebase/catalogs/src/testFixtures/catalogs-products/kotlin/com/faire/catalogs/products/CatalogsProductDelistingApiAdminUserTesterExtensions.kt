package com.faire.catalogs.products

import com.faire.catalogs.products.delisting.endpoint.GetDelistedProductsCountAction
import com.faire.catalogs.test.users.AdminUserTester

internal fun AdminUserTester.getDelistedProductsCount(brandToken: String): Int? {
    return action<GetDelistedProductsCountAction>().getDelistedProductsCount(brandToken).delistedProductsCount
}
