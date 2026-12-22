package com.faire.brand.header

import com.faire.brand.exclusivity.BrandPageExclusivityInfo
import com.faire.brand.exclusivity.ExclusivityActionDisplayInfoStringGenerator
import com.faire.brand.exclusivity.toActiveState
import com.faire.brand.exclusivity.toUnsettledState
import com.faire.brand.promos.toAnalyticsIdentifier
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText.CtaNavigationAction
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction
import com.faire.proto.data.PromoDisplayText.PromoType
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proximity_insight.ProximityInsightBannerVisibilityResolver
import com.faire.proximity_insight.ProximityInsightDecision
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds the header's exclusivity badge, which the proximity insight banner can withhold so that the same offer is
 * not offered twice.
 *
 * Only [State.AVAILABLE] is ever withheld. The other states report the viewer's own agreement and remaining
 * commitment, which the proximity insight banner never mentions, so withholding them would delete information
 * rather than de-duplicate it. That banner is already suppressed in all of those states, so the gate cannot reach
 * them anyway.
 *
 * [com.faire.brand.banner.BrandViewBannerPromoDisplayTextsProducer] drops the matching promo card on the same
 * condition. Both badges say the same thing, so gating one alone leaves the offer on the page anyway.
 *
 * `PENDING` is a pending tag here but an active card in [com.faire.brand.exclusivity.BrandPageExclusivityCardBuilder],
 * which is why [BrandPageExclusivityInfo] carries the raw state.
 */
@Singleton
class BrandViewHeaderExclusivityTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val exclusivityActionDisplayInfoStringGenerator: ExclusivityActionDisplayInfoStringGenerator,
    private val proximityInsightBannerVisibilityResolver: ProximityInsightBannerVisibilityResolver,
) : Producer {
    /**
     * The arm is only consulted in the [State.AVAILABLE] branch, since that is the only state where being shown the
     * proximity insight banner changes what this produces. Consulting it anywhere earlier would record an experiment
     * exposure for viewers who have no available badge to withhold and therefore see the same header in both arms.
     */
    @Produces
    fun produce(
        exclusivityInfo: BrandPageExclusivityInfo?,
        proximityInsightDecision: ProximityInsightDecision,
        sessionData: SessionData,
    ): HeaderTag? {
        if (exclusivityInfo == null) return null

        return when (exclusivityInfo.state) {
            State.AVAILABLE -> if (
                proximityInsightBannerVisibilityResolver.shouldShowBanner(proximityInsightDecision, sessionData)
            ) {
                null
            } else {
                getAvailableExclusivityTag()
            }
            State.PENDING, State.REQUESTED -> getPendingExclusivityTag()
            State.ACTIVE -> getActiveExclusivityTag(exclusivityInfo)
            State.UNSETTLED_AGREEMENT -> getUnsettledExclusivityTag(exclusivityInfo)
            State.BLOCKED, State.NOT_AVAILABLE, State.ZIPCODE_BLOCKED, State.STATE_UNKNOWN, State.NOT_ENABLED, null -> null
        }
    }

    private fun getAvailableExclusivityTag(): HeaderTag {
        return HeaderTag(
            label = stringTranslator.get("brand_view.header.tag.exclusivity.available"),
            ctaNavigationAction = getExclusivityCtaAction(agreementToken = null),
            analyticsIdentifier = EXCLUSIVITY_ANALYTICS_IDENTIFIER,
        )
    }

    private fun getPendingExclusivityTag(): HeaderTag {
        return HeaderTag(
            label = stringTranslator.get("brand_view.header.tag.exclusivity.pending"),
            ctaNavigationAction = getExclusivityCtaAction(agreementToken = null),
            analyticsIdentifier = EXCLUSIVITY_ANALYTICS_IDENTIFIER,
        )
    }

    private fun getActiveExclusivityTag(exclusivityInfo: BrandPageExclusivityInfo): HeaderTag {
        val activeState = exclusivityInfo.toActiveState()
        return HeaderTag(
            label = exclusivityActionDisplayInfoStringGenerator.getActiveExclusivityPromoCardTitle(activeState),
            ctaNavigationAction = getExclusivityCtaAction(agreementToken = activeState.exclusivityAgreementToken),
            analyticsIdentifier = EXCLUSIVITY_ANALYTICS_IDENTIFIER,
        )
    }

    private fun getUnsettledExclusivityTag(exclusivityInfo: BrandPageExclusivityInfo): HeaderTag {
        val unsettledState = exclusivityInfo.toUnsettledState()
        return HeaderTag(
            label = exclusivityActionDisplayInfoStringGenerator.getUnsettledExclusivityPromoCardTitle(unsettledState),
            ctaNavigationAction = getExclusivityCtaAction(agreementToken = unsettledState.exclusivityAgreementToken),
            analyticsIdentifier = EXCLUSIVITY_ANALYTICS_IDENTIFIER,
        )
    }

    private fun getExclusivityCtaAction(agreementToken: Token<EXCLUSIVITY_AGREEMENT>?): CtaNavigationAction {
        return CtaNavigationAction(
            deferredToClientAction = DeferredToClientAction(
                exclusivityMetaData = DeferredToClientAction.ExclusivityMetaData(agreementToken = agreementToken?.id),
            ),
        )
    }
}

private val EXCLUSIVITY_ANALYTICS_IDENTIFIER = PromoType.EXCLUSIVITY.toAnalyticsIdentifier()
