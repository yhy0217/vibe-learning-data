package com.faire.layout.brand_page.producers

import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.search.settings.BrandPageCategoryNavigationUxEligibility
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageGridPageTemplatesResolver @Inject constructor(
    private val settings: Settings,
) {
    fun resolve(sessionData: SessionData, requestInformation: RequestInformation): BrandPageGridPageTemplates {
        val isNavUxTreatment = BrandPageCategoryNavigationUxEligibility.isEnabled(settings, sessionData)
        return BrandPageGridPageTemplates(
            isNavUxTreatment = isNavUxTreatment,
            isFourColumnTablet = !requestInformation.isMobileApp,
        )
    }
}
