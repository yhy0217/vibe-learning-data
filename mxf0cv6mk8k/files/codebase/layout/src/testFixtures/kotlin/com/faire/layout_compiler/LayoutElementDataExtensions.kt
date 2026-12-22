package com.faire.layout_compiler

import com.faire.proto.data.LayoutElementData

/**
 * Test utility extensions for LayoutElementData.
 */
val LayoutElementData.productWithBrandTileProductToken: String?
    get() = this.leanProductWithBrandTile?.product?.product?.token

val LayoutElementData.productWithBrandTileBrandToken: String?
    get() = this.leanProductWithBrandTile?.brand?.token
