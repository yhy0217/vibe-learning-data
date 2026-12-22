package com.faire.shipments.ups_dap

import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.USA

object UpsDapCorridorEligibility {
    fun isEligible(
        fromCountry: ISO3166Alpha3?,
        toCountry: ISO3166Alpha3?,
        enableUsaToInternational: Boolean,
    ): Boolean {
        return fromCountry == USA && (toCountry == USA || (toCountry != null && enableUsaToInternational))
    }
}
