@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.address.Country
import com.faire.address.StateOrProvinceData
import com.faire.common.stripAccents
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private const val LOCATION_SEPARATOR = "/"
private val WORD_BREAKS = Regex("[\\p{Z}\\s$LOCATION_SEPARATOR]+")
private const val WORD_SEPARATOR = "_"

/**
 * Builds the `location` sort keys of the Popular near you table, most specific first: `city/state/country`,
 * `state/country`, then `country`. A state known to [StateOrProvinceData] is keyed by its abbreviation. Parts are
 * lowercased snake_case with accents stripped, where whitespace and the key separator inside a part become `_`.
 * A level that lacks a part is left out.
 */
internal object StoresLikeYoursLocationKeyBuilder {
    fun build(city: String?, state: String?, country: Country): List<String> {
        val countryKey = country.iso3166alpha3.name.lowercase()
        val stateKey = normalize(StateOrProvinceData.from(state, country)?.abbreviation ?: state)
        val cityKey = normalize(city)
        return listOfNotNull(
            if (cityKey != null && stateKey != null) join(cityKey, stateKey, countryKey) else null,
            stateKey?.let { join(it, countryKey) },
            countryKey,
        )
    }

    private fun join(vararg parts: String): String = parts.joinToString(LOCATION_SEPARATOR)

    private fun normalize(value: String?): String? {
        return value?.stripAccents()?.lowercase()?.replace(WORD_BREAKS, WORD_SEPARATOR)?.trim('_')?.ifEmpty { null }
    }
}
