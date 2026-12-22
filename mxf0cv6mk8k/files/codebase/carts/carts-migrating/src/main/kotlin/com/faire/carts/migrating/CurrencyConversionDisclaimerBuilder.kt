package com.faire.carts.migrating

import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat.LONG_DATE_WITH_YEAR
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class CurrencyConversionDisclaimerBuilder @Inject internal constructor(
    private val clock: Clock,
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
) {
    fun buildDisclaimer(
        displayCurrency: CurrencyUnit,
        retailerCurrency: CurrencyUnit,
        totalMoney: FaireMoney,
    ): String? {
        return if (displayCurrency == CurrencyUnit.CAD && retailerCurrency == CurrencyUnit.USD) {
            // Other countries have local currency charging enabled, so this isn't needed for non-Canada requests
            val date = dateFormatter.format(clock.currentDateTime(), LONG_DATE_WITH_YEAR)
            val usdAmount = if (totalMoney.amountCents!!.rem(100L) == 0L) {
                totalMoney.amountCents!!.div(100L).toString()
            } else {
                "%.2f".format(totalMoney.amountCents!!.toDouble().div(100L))
            }
            stringTranslator.get("checkout.cad_disclaimer", date, usdAmount)
        } else {
            null
        }
    }
}
