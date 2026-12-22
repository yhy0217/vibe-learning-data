package com.faire.search_suggestions.producers.typeahead

/**
 * A recent search term with the timestamp it was last performed at.
 */
internal data class RecentSearchWithTimestamp(
    val searchTerm: String,
    val timestampMillis: Long,
)
