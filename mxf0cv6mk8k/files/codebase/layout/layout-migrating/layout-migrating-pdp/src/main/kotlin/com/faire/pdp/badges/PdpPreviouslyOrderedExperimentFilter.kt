package com.faire.pdp.badges

import com.faire.badges.filters.BadgeExperimentFilter
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.runIf
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.PREVIOUSLY_ORDERED
import com.faire.scope.LegacyRenderingConfig
import com.faire.scope.LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PdpPreviouslyOrderedExperimentFilter @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) : BadgeExperimentFilter {
    override fun filterBadges(
        productsToBadgesMap: Map<Token<PRODUCT>, List<Badge>>,
        renderingConfig: LegacyRenderingConfig?,
    ): Map<Token<PRODUCT>, List<Badge>> {
        if (renderingConfig != PRODUCT_DETAILS_PAGE_PRODUCT) return productsToBadgesMap

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: return productsToBadgesMap
        val hidePreviouslyOrdered = settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715)

        return productsToBadgesMap.mapValues { (_, badges) ->
            badges.map { badge ->
                badge.runIf(badge.type == PREVIOUSLY_ORDERED) {
                    badge.copy(
                        displayToUser = if (hidePreviouslyOrdered) false else badge.displayToUser,
                        xpSettings = listOf(QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715.name),
                    )
                }
            }
        }
    }
}
