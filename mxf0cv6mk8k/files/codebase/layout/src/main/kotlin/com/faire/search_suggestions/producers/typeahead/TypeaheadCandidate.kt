package com.faire.search_suggestions.producers.typeahead

import com.faire.proto.data.SearchSuggestionItem
import com.faire.suggestions.SuggestionCandidateKey
import com.faire.suggestions.SuggestionCandidateKey.Companion.candidateKey

/**
 * A retrieved typeahead candidate, before any display cap or ordering decision. Carrying the rendered
 * [item] lets selection move ahead of ranking without moving rendering at the same time.
 */
internal data class TypeaheadCandidate(
    val key: SuggestionCandidateKey,
    val dedupeKey: String,
    /** Breaks dedup ties, which scores cannot. Lower wins. */
    val sourcePriority: Int,
    /** Two brands sharing a name are distinct results, so they never collapse into each other. */
    val isBrand: Boolean,
    val item: SearchSuggestionItem,
) {
    val isRecentSearch: Boolean
        get() = item.variant == SearchSuggestionItem.ItemVariant.RECENT_SEARCH

    companion object {
        fun of(item: SearchSuggestionItem, text: String): TypeaheadCandidate = TypeaheadCandidate(
            key = item.candidateKey(),
            dedupeKey = normalizeForDedupe(text),
            sourcePriority = sourcePriority(item.variant),
            isBrand = item.variant == SearchSuggestionItem.ItemVariant.RECENT_BRAND,
            item = item,
        )

        /** Lowercase, hyphens to spaces, so near-identical query texts share a key. */
        fun normalizeForDedupe(text: String): String = text.lowercase().replace('-', ' ')

        private fun sourcePriority(variant: SearchSuggestionItem.ItemVariant?): Int =
            if (variant == SearchSuggestionItem.ItemVariant.RECENT_SEARCH) 0 else 1
    }
}
