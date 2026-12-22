package com.faire.shipping.pallet_shipping.service.retailer_preferences

import com.faire.api.requireRequest
import com.faire.proto.data.RetailerPalletPreference.RETAILER_PALLET_PREFERENCE_UNKNOWN
import com.faire.proto.data.RetailerPalletPreference.UNCONFIRMED
import com.faire.proto.shipping.RetailerAddressPalletPreferenceList

internal object RetailerAddressPalletPreferenceRequestValidator {
    /**
     * Bounds the per-request fan-out: each entry costs one indexed address lookup plus one upsert, and
     * duplicates are rejected, so this is also the most rows a request can touch. Clients send a
     * retailer's active shipping addresses, which is small (p99 is 4). 50 is a generous ceiling, not
     * a measured limit; it mirrors `maxSize` on `RetailerAddressPalletPreferenceList.preferences`.
     */
    internal const val MAX_PREFERENCES = 50

    fun validate(request: RetailerAddressPalletPreferenceList) {
        requireRequest(request.preferences.isNotEmpty()) {
            "At least one pallet preference is required"
        }
        requireRequest(request.preferences.size <= MAX_PREFERENCES) {
            "At most $MAX_PREFERENCES pallet preferences can be updated at once"
        }
        requireRequest(request.preferences.all { it.addressToken != null && it.preference != null }) {
            "Every pallet preference needs an addressToken and a preference"
        }
        requireRequest(request.preferences.none { it.preference == RETAILER_PALLET_PREFERENCE_UNKNOWN }) {
            "A pallet preference must be ACCEPTED, DECLINED or UNCONFIRMED"
        }
        val addressTokens = request.preferences.map { it.addressToken }
        requireRequest(addressTokens.toSet().size == addressTokens.size) {
            "Duplicate addressToken found while updating pallet preferences"
        }
        val unconfirmedWithoutOrderToken = request.promptedOrderToken == null &&
            request.preferences.any { it.preference == UNCONFIRMED }
        requireRequest(!unconfirmedWithoutOrderToken) {
            "An UNCONFIRMED pallet preference is a prompt dismissal and requires promptedOrderToken"
        }
    }
}
