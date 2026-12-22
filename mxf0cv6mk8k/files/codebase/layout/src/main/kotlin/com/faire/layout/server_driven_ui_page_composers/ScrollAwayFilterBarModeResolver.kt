package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CatNavLayoutSetting.SCROLL_AWAY_FILTER_BAR_MOBILE_261201
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the filter bar mode for the Search and CatNav results FPS section under
 * [SCROLL_AWAY_FILTER_BAR_MOBILE_261201].
 *
 * Returns null (mode unset) for control, web, and requests without a retailer session. Clients already
 * render an unset mode as sticky, so this keeps the control payload identical to the pre-experiment one.
 * The setting is only read for retailer mobile app requests so web and logged-out traffic is never assigned.
 */
@Singleton
internal class ScrollAwayFilterBarModeResolver @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
) {
    fun resolve(sessionData: SessionData?): FilterBarMode? {
        if (!CatNavPageResolver.isMobileApp(actionScopedRequestInformation.getIfInScope())) return null
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null

        val isScrollAway = settings.getAndRecordAssignment(retailerSessionData, SCROLL_AWAY_FILTER_BAR_MOBILE_261201)
        return if (isScrollAway) FilterBarMode.SCROLL_AWAY else null
    }

    /**
     * Reorder hub and Faire Source can also be served through the CatNav endpoints; they are outside this
     * experiment, so they keep the mode unset and never assign.
     */
    fun resolveForCategoryPage(sessionData: SessionData?, categoryPathIdentifier: String?): FilterBarMode? {
        if (!CatNavPageResolver.isEligibleForScrollAwayFilterBar(categoryPathIdentifier)) return null

        return resolve(sessionData)
    }
}
