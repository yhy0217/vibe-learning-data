package com.faire.brand.seams

import com.faire.address.Country
import org.joda.time.DateTime

data class BrandPageNewArrivalsFreeShippingBrandData(
    val shipsFromCountry: Country,
    val featuredNewArrivalsStartAt: DateTime?,
    val fdAdoptionIncentiveCompletedAt: DateTime?,
)
