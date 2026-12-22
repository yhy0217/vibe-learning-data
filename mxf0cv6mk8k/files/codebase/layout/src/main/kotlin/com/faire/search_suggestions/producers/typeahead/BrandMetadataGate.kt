package com.faire.search_suggestions.producers.typeahead

import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.settings.Settings

/**
 * [SEARCH_SUGGESTIONS_BRAND_METADATA_260831] enables brand subtitles.
 *
 * [isEnabled] additionally covers [HeterogeneousRankingGate], whose merged list has no "Brands"
 * header. Use [settingsEnabled] for behavior that is specifically about the metadata
 * experiment — e.g. the engagement-based brand sort — so the ranking XP does not also change
 * result composition.
 */
internal object BrandMetadataGate {
    fun isEnabled(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
        recordAssignment: Boolean,
    ): Boolean {
        // Checked first and without recording: metadata is on regardless of the setting below,
        // so this cohort would otherwise pollute experiment assignment counts for no reason.
        if (HeterogeneousRankingGate.isEnabled(settings, retailerSessionData)) return true
        return settingsEnabled(settings, retailerSessionData, recordAssignment)
    }

    fun settingsEnabled(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
        recordAssignment: Boolean,
    ): Boolean = if (recordAssignment) {
        settings.getAndRecordAssignment(retailerSessionData, SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
    } else {
        settings.get(retailerSessionData, SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
    }
}
