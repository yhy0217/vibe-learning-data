package com.faire.brand.exclusivity

import com.faire.core.money.isZero
import com.faire.core.session.CurrentUser
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.ExclusivityAgreementRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import org.joda.time.Days

@Singleton
class ExclusivityActionDisplayInfoStringGenerator @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val moneyChanger: MoneyChanger,
    private val currencyUnitProvider: ActionScoped<CurrencyUnit>,
    private val clock: Clock,
    private val dateFormatter: DateFormatter,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun getExclusivityRequestedPromoCardTitle(state: ExclusivityState.Requested): String {
        return if (state.state == ExclusivityAgreementRequest.State.WAITING_ON_RETAILER) {
            stringTranslator.get("brand_view.promo.exclusivity.counter_offer.title")
        } else {
            stringTranslator.get("brand_view.promo.exclusivity.requested.title")
        }
    }

    fun getExclusivityRequestedPromoCardNote(state: ExclusivityState.Requested): String {
        val retailerCurrency = currencyUnitProvider.get()
        val minimumAmount = state.brandCounterOfferCommitmentSpend ?: state.retailerRequestedCommitmentSpend
        val formattedAmount = moneyFormatter.format(
            money = moneyChanger.convert(minimumAmount, retailerCurrency),
            showCents = NEVER,
        )
        return if (state.state == ExclusivityAgreementRequest.State.WAITING_ON_RETAILER) {
            stringTranslator.get("brand_view.promo.exclusivity.counter_offer.note", formattedAmount)
        } else {
            stringTranslator.get("brand_view.promo.exclusivity.requested.note", formattedAmount)
        }
    }

    fun getUnsettledExclusivityPromoCardTitle(state: ExclusivityState.Unsettled): String {
        val formattedBalance = moneyFormatter.format(state.commitmentBalanceLeftToSpend)
        return stringTranslator.get("brand_view.promo.exclusivity.unsettled.title", formattedBalance)
    }

    fun getActiveExclusivityPromoCardTitle(
        state: ExclusivityState.Active,
    ): String {
        val formattedBalance = moneyFormatter.format(state.commitmentBalanceLeftToSpend, showCents = NEVER)
        val endAt = state.exclusivityAgreementEndAt!!
        val formattedExpiryDate = dateFormatter.formatWithLocale(
            date = endAt,
            localeKey = localeKeyProvider.get(),
            format = FaireDateFormat.SHORT_DATE,
        )

        return if (state.commitmentBalanceLeftToSpend.isZero()) {
            stringTranslator.get("brand_view.promo.exclusivity.active.spend_met.title", formattedExpiryDate)
        } else {
            stringTranslator.get("brand_view.promo.exclusivity.active.title", formattedBalance, formattedExpiryDate)
        }
    }

    fun getActiveExclusivityPromoCardNote(
        state: ExclusivityState.Active,
    ): String? {
        val daysToExpire = Days.daysBetween(clock.currentDateTime(), state.exclusivityAgreementEndAt!!).days

        return if (state.commitmentBalanceLeftToSpend.isZero() && daysToExpire > 0) {
            stringTranslator.get("brand_view.promo.exclusivity.active.spend_met.note")
        } else {
            null
        }
    }
}
