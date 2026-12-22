package com.faire.brand.about

import com.faire.address.Country
import com.faire.brand_view.BrandViewAboutResponse.BrandInformationEntry
import com.faire.core.protos.getBasedInDisplayValue
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandAboutInformationEntriesProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
) : Producer {
    @Produces
    fun produce(brand: Brand): List<BrandInformationEntry> {
        val formattedShipsFromCountry = Country.from(brand.shipsFromCountry)?.let { stringTranslator.getCountryName(it) }
        val formattedMadeInCountry = Country.from(brand.madeIn)?.let { stringTranslator.getCountryName(it) }

        val entries = listOf(
            stringTranslator.get("brand_view.about.established_in") to brand.creationYear?.toString(),
            stringTranslator.get("brand_view.about.based_in") to brand.getBasedInDisplayValue(stringTranslator),
            stringTranslator.get("brand_view.about.ships_from") to formattedShipsFromCountry,
            stringTranslator.get("brand_view.about.products_made_in") to formattedMadeInCountry,
            stringTranslator.get("brand_view.about.minimum") to formatMinimum(brand.firstOrderMinimumAmount),
            stringTranslator.get("brand_view.about.reorder_min") to formatMinimum(brand.reorderMinimumAmount),
            stringTranslator.get("brand_view.about.fulfillment_time") to getLeadTimeString(brand),
        )

        return entries.mapNotNull { (key, value) ->
            value?.let { BrandInformationEntry(key = key, value_ = it) }
        }
    }

    private fun formatMinimum(money: FaireMoney?): String? = money?.let { moneyFormatter.format(it, showCents = ShowCents.NONZERO) }

    private fun getLeadTimeString(brand: Brand): String? {
        val lowerBoundDays = brand.lowerBoundLeadTimeDays ?: brand.leadTimeDays ?: return null

        return when (val upperBoundDays = brand.upperBoundLeadTimeDays) {
            null, lowerBoundDays ->
                stringTranslator.get("brand_view.about.lead_time.days", mapOf("count" to lowerBoundDays))
            else -> stringTranslator.get("brand_view.about.lead_time.range", lowerBoundDays, upperBoundDays)
        }
    }
}
