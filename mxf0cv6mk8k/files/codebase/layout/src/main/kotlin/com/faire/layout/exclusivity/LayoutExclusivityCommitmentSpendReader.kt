package com.faire.layout.exclusivity

import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.exclusivity_agreement.CommitmentSpendAmountCalculator
import com.faire.exclusivity_agreement.ExclusivityAgreementUtils
import com.faire.layout.persistence.BrandOrderCurrencyConversionRateQueries
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.money.MoneyChanger
import com.faire.persistence.QuerySource
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * An agreement's spend so far and the spend still needed to meet its minimum, both in the reading side's currency.
 */
internal data class LayoutExclusivityCommitmentSpend(
    val commitmentSpent: FaireMoney,
    val commitmentRemaining: FaireMoney,
)

/**
 * Computes an exclusivity agreement's commitment spend: orders in the agreement window (courtesy period through the
 * earlier of end and conclusion) summed in the brand's shop currency, then converted to the reading side's currency.
 *
 * Returns null, never zero, when data the figure depends on is missing, so callers show no spend message rather than
 * a wrong "spend met" one.
 */
@Singleton
internal class LayoutExclusivityCommitmentSpendReader @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val exclusivityAgreementUtils: ExclusivityAgreementUtils,
    private val orderResolver: LayoutCommitmentSpendOrderResolver,
) {
    fun getRetailerCommitmentSpend(
        session: ReadSession,
        agreement: ExclusivityAgreementSummary,
    ): LayoutExclusivityCommitmentSpend? {
        return getCommitmentSpend(session = session, agreement = agreement, querySource = QuerySource.RETAILER)
    }

    /**
     * The spend as [querySource] sees it: [QuerySource.RETAILER] counts every uncanceled order and reports in the
     * retailer's currency, [QuerySource.BRAND] counts only orders the brand has accepted and reports in the brand's
     * shop currency.
     */
    fun getCommitmentSpend(
        session: ReadSession,
        agreement: ExclusivityAgreementSummary,
        querySource: QuerySource,
    ): LayoutExclusivityCommitmentSpend? {
        val retailerToken = agreement.retailerToken ?: return null
        val minimumSpendAmountCents = agreement.minimumSpendAmountCents ?: return null
        val minimumSpendCurrency = agreement.minimumSpendCurrency ?: return null
        val brandCurrency = BrandQueries.findByTokenOrNull(session, agreement.brandToken)?.shopCurrency ?: return null
        val retailerCurrency = RetailerQueries.findByTokenOrNull(session, retailerToken)?.currency ?: return null
        val reportingCurrency = when (querySource) {
            QuerySource.RETAILER -> retailerCurrency
            QuerySource.BRAND -> brandCurrency
        }

        val commitmentSpentInBrandCurrency = getCommitmentSpentInBrandCurrency(
            session = session,
            retailerToken = retailerToken,
            brandToken = agreement.brandToken,
            brandCurrency = brandCurrency,
            startAt = exclusivityAgreementUtils.getCourtesyPeriodStartDate(
                startDate = agreement.startAt,
                isRenewal = agreement.previousAgreementToken != null,
            ),
            endAt = DateTimes.min(agreement.endAt, agreement.concludedAt ?: agreement.endAt),
            querySource = querySource,
        ) ?: return null
        val commitmentRemainingInBrandCurrency = CommitmentSpendAmountCalculator.calculateCommitmentRemaining(
            minimumSpend = moneyChanger.convert(moneyOf(minimumSpendAmountCents, minimumSpendCurrency), brandCurrency),
            commitmentSpent = commitmentSpentInBrandCurrency,
        )

        return LayoutExclusivityCommitmentSpend(
            commitmentSpent = moneyChanger.convert(commitmentSpentInBrandCurrency, reportingCurrency),
            commitmentRemaining = moneyChanger.convert(commitmentRemainingInBrandCurrency, reportingCurrency),
        )
    }

    private fun getCommitmentSpentInBrandCurrency(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        brandCurrency: CurrencyUnit,
        startAt: DateTime,
        endAt: DateTime,
        querySource: QuerySource,
    ): FaireMoney? {
        val candidates = BrandOrderQueries.findExclusivityCommitmentSpendCandidates(
            session = session,
            retailerToken = retailerToken,
            brandToken = brandToken,
            startAt = startAt,
            endAt = endAt,
            querySource = querySource,
        )
        val orders = orderResolver.selectOrdersInWindow(
            candidates = candidates,
            originalCreatedAtByToken = BrandOrderQueries.findSourceCreatedAtByTokens(
                session = session,
                brandOrderTokens = candidates.mapNotNullTo(mutableSetOf()) { it.originalBrandOrderToken },
            ),
            startAt = startAt,
            endAt = endAt,
        )

        val orderTokens = orders.mapTo(mutableSetOf()) { it.token }
        val ratesByOrder = BrandOrderCurrencyConversionRateQueries.findByBrandOrderTokens(session, orderTokens)
            .groupBy { it.brandOrderToken }
        val orderAmounts = orders.map { order ->
            orderResolver.resolveOrderAmount(
                order = order,
                conversionRates = ratesByOrder[order.token].orEmpty(),
                brandCurrency = brandCurrency,
            ) ?: return null
        }

        return CommitmentSpendAmountCalculator.calculateCommitmentSpent(
            orderAmounts = orderAmounts,
            brandCurrency = brandCurrency,
        )
    }
}
