package com.faire.catalogs.products.service

import com.faire.address.Country
import com.faire.address.country
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.containsDuplicates
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint

/**
 * The catalogs RPC validates before writing so it can return a 400 that identifies the invalid input.
 * The bulk editor's batch-update path will need the same response. The write service uses `require`
 * for invalid country codes, which would otherwise surface as a 500.
 *
 * The browser endpoint's picker only offers states in the selected country, so it cannot produce a
 * mismatched pair. A pair such as `USA` with `CAN_ON` could otherwise be stored but would never
 * match a retailer, silently doing nothing.
 */
internal object ProductGeoRestrictionsRequestValidator {
    fun validate(geoRestrictions: List<GeoConstraint>) {
        for (restriction in geoRestrictions) {
            requireRequest(restriction.countryGroup == null) {
                "countryGroup is not supported on geo restrictions; set country instead"
            }

            val countryCode = requireRequestNotNull(restriction.country) {
                "country is required on each geo restriction"
            }
            val country = requireRequestNotNull(Country.fromIsoCode(countryCode)) {
                "Invalid country code: ${countryCode.name}"
            }

            val stateOrProvince = restriction.stateOrProvince
            if (stateOrProvince != null && stateOrProvince != StateOrProvince.STATE_OR_PROVINCE_UNKNOWN) {
                requireRequest(stateOrProvince.country == country) {
                    "State ${stateOrProvince.name} does not belong to country ${countryCode.name}"
                }
            }
        }

        requireRequest(
            !geoRestrictions.containsDuplicates { restriction ->
                restriction.country to restriction.stateOrProvince
            },
        ) {
            "Cannot specify duplicate geo restrictions"
        }
    }
}
