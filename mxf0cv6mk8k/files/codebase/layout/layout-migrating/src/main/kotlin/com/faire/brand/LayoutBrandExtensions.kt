package com.faire.brand

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.localization.ImplicitLocaleStringTranslator
import com.faire.proto.layout.LayoutBrand
import org.joda.time.DateTime

fun LayoutBrand.getBasedInDisplayValue(stringTranslator: ImplicitLocaleStringTranslator? = null): String? {
    return BrandBasedInFormatter.getBasedInDisplayValue(
        basedInCity = basedInCity,
        basedInState = LegacyStateOrProvince.from(basedInState),
        basedInCountry = Country.from(basedInCountry),
        stringTranslator = stringTranslator,
    )
}

fun LayoutBrand.isNewBrand(now: DateTime): Boolean {
    return firstActiveAt != null && DateTime(firstActiveAt).isAfter(now.minusDays(30))
}
