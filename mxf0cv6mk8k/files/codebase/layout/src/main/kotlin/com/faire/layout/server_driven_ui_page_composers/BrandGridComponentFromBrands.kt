package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.RpcBrand
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.Component
import com.faire.proto.data.Image

internal interface BrandGridComponentFromBrands {
    fun getBrandGridComponent(
        retailerToken: Token<RETAILER>,
        categoryPageIdentifier: String,
        rpcBrands: List<RpcBrand>,
        requestId: String,
        navigationTree: CategoryTree,
        productImagesByBrand: Map<Token<BRAND>, List<Image>> = mapOf(),
        filterKeys: List<String> = listOf(),
        displayPage: ComponentDisplayPage,
    ): Component?
}
