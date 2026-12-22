package com.faire.layout.browse_landing_page

import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabRemovalTreatmentResolver @Inject internal constructor(
    private val settings: Settings,
) {
    fun isInTreatment(context: LayoutCompilerContext): Boolean {
        if (!context.requestInformation.isMobileApp) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return false
        return settings.get(retailerSessionData, MOBILE_BROWSE_TAB_REMOVAL_261008)
    }
}
