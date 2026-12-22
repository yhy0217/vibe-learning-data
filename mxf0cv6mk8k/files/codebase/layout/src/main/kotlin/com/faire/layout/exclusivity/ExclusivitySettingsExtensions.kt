package com.faire.layout.exclusivity

import com.faire.core.session.SessionData
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings

internal fun Settings.shouldSkipExclusivityComputations(sessionData: SessionData): Boolean {
    val retailerToken = sessionData.retailerToken ?: return false
    return !get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915)
}
