package com.faire.catalogs.persistence.geo_restrictions.service

import com.faire.address.Country
import com.faire.common.mapToSet
import com.faire.proto.geo.GeoConstraint

/**
 * Parses and validates [GeoConstraint] protos into [RestrictionKey]s, rejecting constraints with a
 * missing or unrecognized country code, or that duplicate another constraint in the same request.
 */
internal object ProductGeoRestrictionKeyParser {
    fun parse(geoRestrictions: List<GeoConstraint>): Set<RestrictionKey> {
        val keys = geoRestrictions.mapToSet { constraint ->
            val countryCode = requireNotNull(constraint.country) {
                "Country code must be provided in geo restriction"
            }
            val country = requireNotNull(Country.fromIsoCode(countryCode)) {
                "Invalid country code: $countryCode"
            }
            RestrictionKey(country, constraint.stateOrProvince)
        }

        require(keys.size == geoRestrictions.size) {
            "Duplicate geo restrictions are not allowed. " +
                "Found ${geoRestrictions.size} restrictions but only ${keys.size} unique."
        }

        return keys
    }
}
