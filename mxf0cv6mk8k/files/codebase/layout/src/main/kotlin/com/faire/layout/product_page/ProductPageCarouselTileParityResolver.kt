package com.faire.layout.product_page

import com.faire.core.session.RetailerSessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductPageCarouselTileParityResolver @Inject constructor(
    private val settings: Settings,
) {
    fun showXLargeTile(context: LayoutCompilerContext): Boolean {
        if (context.platform == LayoutElement.Platform.APP) return false
        if (context.sessionData.isLoggedOut) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return false

        return settings.get(retailerSessionData, PDP_CAROUSEL_TILE_PARITY_XP_261022)
    }
}
