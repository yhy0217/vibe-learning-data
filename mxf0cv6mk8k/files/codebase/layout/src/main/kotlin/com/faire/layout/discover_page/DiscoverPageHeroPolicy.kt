package com.faire.layout.discover_page

import com.faire.core.env.Env
import com.faire.layout.LayoutServiceSetting.ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DiscoverPageHeroPolicy @Inject constructor(
    private val env: Env,
    private val settings: Settings,
) {
    fun usesNativeHero(context: LayoutCompilerContext): Boolean =
        context.platform == LayoutElement.Platform.WEB &&
            !context.convertToLegacyLayoutElementComponents &&
            (env.isLocal || env.isStagingOrPrerelease) &&
            context.sessionData.isLoggedOut &&
            settings.get(ENABLE_LOGGED_OUT_DISCOVER_SDUI_261208)

    companion object {
        fun isHiddenByGrid(data: List<RecommenderData>): Boolean =
            data.any { recommenderData ->
                recommenderData.type == ComponentType.PRODUCT_TILE_GRID &&
                    recommenderData.onClickEventName != OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL
            }
    }
}
