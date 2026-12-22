package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.exclusivity_promo.ExclusivityPromoLabelRenderer
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.ExclusivitySetting.EXCLUSIVITY_PROMO_BANNER_ICON
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val EXCLUSIVITY_ACTIVE_STATES = setOf(State.ACTIVE, State.PENDING)

/**
 * Builds the PDP exclusivity info text from [ExclusivityPromoLabelRenderer] plus the banner icon setting.
 *
 * For `ACTIVE` and `PENDING`, [render] passes the agreement's `endAt` and the remaining commitment spend from
 * [LayoutExclusivityCommitmentSpendReader]. It reads only the active agreement, because the state cascade puts
 * `UNSETTLED_AGREEMENT` ahead of `ACTIVE`/`PENDING`, so the unsettled fallback is never reached for the states
 * that read it. Every other state passes both as null, which the renderer ignores.
 *
 * **Unknown spend shows no message.** When a row the agreement's spend depends on has not been replicated or
 * backfilled, the reader returns null, and [render] returns null rather than calling the renderer: a null remaining
 * spend would fall through to the "spend met" message for a retailer who may still owe spend.
 *
 * [resolve] answers from [ExclusivityAgreementStateProducerGraph], which reads the session's retailer, so a
 * retailer that is not the session's gets no message rather than someone else's.
 */
@Singleton
internal class LayoutExclusivityInfoTextResolver @Inject constructor(
    private val exclusivityAgreementStateProducerGraph: ExclusivityAgreementStateProducerGraph,
    private val exclusivityCommitmentSpendReader: LayoutExclusivityCommitmentSpendReader,
    private val exclusivityPromoLabelRenderer: ExclusivityPromoLabelRenderer,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val transactor: Transactor,
) {
    fun resolve(retailer: Retailer?, brand: Brand): Resolution? {
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        if (!settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915)) return null
        if (sessionDataProvider.get()?.retailerToken != retailerToken) return null

        val brandToken = brand.token!!.toToken<BRAND>()
        val hasOtherExclusivityAgreement = transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
            ).isNotEmpty()
        }
        val state = exclusivityAgreementStateProducerGraph.produces(brandToken)[brandToken]
        return Resolution(
            state = state,
            message = render(
                retailerToken = retailerToken,
                brand = brand,
                state = state,
                hasOtherExclusivityAgreement = hasOtherExclusivityAgreement,
            ),
        )
    }

    /**
     * Returns null without rendering when [state] is `ACTIVE` or `PENDING` and the active agreement or its
     * remaining commitment spend cannot be read; see the class KDoc.
     */
    fun render(
        retailerToken: Token<RETAILER>,
        brand: Brand,
        state: State?,
        hasOtherExclusivityAgreement: Boolean,
    ): InformationMessage? {
        val brandToken = brand.token!!.toToken<BRAND>()
        val activeAgreementTerms = if (state in EXCLUSIVITY_ACTIVE_STATES) {
            findActiveAgreementTerms(retailerToken, brandToken) ?: return null
        } else {
            null
        }

        return exclusivityPromoLabelRenderer.buildExclusivityInfoText(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = brand.name!!,
            exclusivityAvailabilityState = state,
            exclusivityAvailabilityExpiresAt = activeAgreementTerms?.endAt,
            exclusivityCommitmentRemainingSpending = activeAgreementTerms?.commitmentRemaining,
            hasOtherExclusivityAgreement = hasOtherExclusivityAgreement,
            bannerIconUrl = settings.get(EXCLUSIVITY_PROMO_BANNER_ICON),
        )
    }

    /**
     * Takes the last matching agreement, as the monolith's `RealActiveExclusivityAgreementBatchProducer` keys the
     * same query with `associateBy`.
     */
    private fun findActiveAgreementTerms(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): ActiveAgreementTerms? {
        return transactor.callReplicaReadOnly { session ->
            val agreement = ExclusivityAgreementQueries.findActiveExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
            ).lastOrNull() ?: return@callReplicaReadOnly null
            val commitmentSpend = exclusivityCommitmentSpendReader.getRetailerCommitmentSpend(
                session = session,
                agreement = ExclusivityAgreementSummary(agreement),
            ) ?: return@callReplicaReadOnly null
            ActiveAgreementTerms(endAt = agreement.endAt, commitmentRemaining = commitmentSpend.commitmentRemaining)
        }
    }

    data class Resolution(val state: State?, val message: InformationMessage?)

    private data class ActiveAgreementTerms(
        val endAt: DateTime,
        val commitmentRemaining: FaireMoney,
    )
}
