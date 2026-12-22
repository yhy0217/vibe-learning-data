package com.faire.layout.proximity_insight

import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.proximity_insight.ProximityInsightViewer
import com.faire.proximity_insight.ProximityInsightViewerProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Layout's [ProximityInsightViewerProvider], over the session it already resolved for the request. */
@Singleton
internal class LayoutProximityInsightViewerProvider @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : ProximityInsightViewerProvider {
    override fun getViewerOrNull(): ProximityInsightViewer? {
        val retailerSession = currentSessionInfoProvider.getIfInScope() as? RetailerSessionInfo ?: return null

        return ProximityInsightViewer(
            retailerToken = retailerSession.retailerToken,
            country = retailerSession.country,
            identityConfirmed = retailerSession.identityConfirmed,
            isOnlineOnly = retailerSession.isOnlineOnly,
            lastOrderAt = retailerSession.lastOrderAt,
        )
    }
}
