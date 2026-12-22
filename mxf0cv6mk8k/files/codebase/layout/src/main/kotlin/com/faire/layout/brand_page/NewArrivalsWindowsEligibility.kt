package com.faire.layout.brand_page

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.ResultsSubsetCount
import com.faire.search.filters.brands.ResultsSubsetKeys
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.search.settings.BrandPageNewTabDateSectionsEnabledSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_ENABLED_261104
import com.faire.search.settings.BrandPageNewTabDateSectionsXpSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal enum class NewArrivalsWindowsDecision {
    NOT_ELIGIBLE,
    CONTROL,
    TREATMENT,
    ;

    val settingsToAssignOnView: List<String>
        get() = if (this == NOT_ELIGIBLE) listOf() else listOf(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
}

@Singleton
internal class NewArrivalsWindowsEligibility @Inject constructor(
    private val settings: Settings,
) {
    fun forTabRow(sessionData: SessionData?, subsetCount: ResultsSubsetCount?): NewArrivalsWindowsDecision {
        val hasWeeklyCount = subsetCount?.subsetKey == ResultsSubsetKeys.DAYS_SINCE_FIRST_PURCHASABLE_UNDER_7 &&
            (subsetCount.count ?: 0L) >= 1L
        if (!hasWeeklyCount) return NewArrivalsWindowsDecision.NOT_ELIGIBLE
        return decide(sessionData)
    }

    fun forGrid(sessionData: SessionData?, filterKeys: List<String>, query: String?): NewArrivalsWindowsDecision {
        if (!query.isNullOrBlank() || filterKeys.none { it.isNewArrivalsTabKey() }) {
            return NewArrivalsWindowsDecision.NOT_ELIGIBLE
        }
        return decide(sessionData)
    }

    private fun decide(sessionData: SessionData?): NewArrivalsWindowsDecision {
        val retailer = RetailerSessionData.fromSessionData(sessionData) ?: return NewArrivalsWindowsDecision.NOT_ELIGIBLE
        if (!settings.get(retailer, BRAND_PAGE_NEW_TAB_DATE_SECTIONS_ENABLED_261104) ||
            !settings.get(retailer, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514)
        ) {
            return NewArrivalsWindowsDecision.NOT_ELIGIBLE
        }
        return if (settings.get(retailer, BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104)) {
            NewArrivalsWindowsDecision.TREATMENT
        } else {
            NewArrivalsWindowsDecision.CONTROL
        }
    }
}
