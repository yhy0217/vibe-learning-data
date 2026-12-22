package com.faire.catalogs.persistence.geo_restrictions.service

import com.faire.address.Country
import com.faire.proto.data.StateOrProvince

/**
 * Key for uniquely identifying a geo restriction based on country and optional state/province.
 */
internal data class RestrictionKey(
    val country: Country,
    val stateOrProvince: StateOrProvince?,
)
