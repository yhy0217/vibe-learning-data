package com.faire.layout_compiler.product_tiles.producers

import com.faire.badges.GuidepostSetting
import com.faire.core.session.SessionData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class DebugBadgesVisibilityResolver @Inject internal constructor(
    private val settings: Settings,
) {
    fun shouldShowDebugBadges(sessionData: SessionData): Boolean {
        val retailerToken = sessionData.retailerToken ?: return false
        return sessionData.isEmployeeImpersonating == true &&
            settings.get(retailerToken, GuidepostSetting.DEBUG_BADGES_ENABLED)
    }
}
