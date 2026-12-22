package com.faire.layout.thematic_ideas

import com.faire.proto.data.PreSignUpActivity
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData

internal object ThematicIdeasGenerationDataSizer {
    const val MAX_INPUT_CHARS = 2048
    const val MAX_SEARCH_QUERIES = 2

    // Covers ~99.6% of retailer search queries; 2 fully HTML-escaped queries still fit MAX_INPUT_CHARS.
    const val MAX_SEARCH_QUERY_CHARS = 40
    private const val MAX_ACTIVITY_FIELD_CHARS = 200

    fun fit(
        input: ThematicIdeasGenerationData,
        maxChars: Int = MAX_INPUT_CHARS,
        serialize: (ThematicIdeasGenerationData) -> String,
    ): String {
        require(maxChars > 0) { "maxChars must be positive, was $maxChars" }

        val bounded = input.copy(
            preSignUpActivities = input.preSignUpActivities.boundedNewestFirst(),
            preSignUpActivitiesV2 = input.preSignUpActivitiesV2.boundedNewestFirst(),
            recentSearchQueries = input.recentSearchQueries.take(MAX_SEARCH_QUERIES).map(::truncateSearchQuery),
        )

        val candidates = if (bounded.hasEngagement()) {
            sequenceOf(bounded.copy(preSignUpActivities = listOf(), preSignUpActivitiesV2 = listOf()))
        } else {
            generateSequence(bounded) { it.dropOldestPreSignUpActivity() }
        }

        val fitting = candidates.map(serialize).firstOrNull { it.length <= maxChars }
        if (fitting != null) {
            return fitting
        }

        return trimDescriptionToFit(candidates.last(), maxChars, serialize)
    }

    fun truncateSearchQuery(query: String): String {
        val truncated = query.take(MAX_SEARCH_QUERY_CHARS)
        return if (truncated.lastOrNull()?.isHighSurrogate() == true) truncated.dropLast(1) else truncated
    }

    private fun ThematicIdeasGenerationData.hasEngagement(): Boolean {
        return recentSearchQueries.isNotEmpty() ||
            clickedProductTokens.isNotEmpty() ||
            recentCartedProductTokens.isNotEmpty() ||
            recentOrderedProductTokens.isNotEmpty()
    }

    private fun ThematicIdeasGenerationData.dropOldestPreSignUpActivity(): ThematicIdeasGenerationData? = when {
        preSignUpActivitiesV2.isNotEmpty() -> copy(preSignUpActivitiesV2 = preSignUpActivitiesV2.dropLast(1))
        preSignUpActivities.isNotEmpty() -> copy(preSignUpActivities = preSignUpActivities.dropLast(1))
        else -> null
    }

    private fun trimDescriptionToFit(
        data: ThematicIdeasGenerationData,
        maxChars: Int,
        serialize: (ThematicIdeasGenerationData) -> String,
    ): String {
        val description = data.signupStoreDescription
        val withoutDescriptionJson = serialize(data.copy(signupStoreDescription = null))
        if (description == null || withoutDescriptionJson.length > maxChars) {
            // Capped queries plus the 4-token budget fit maxChars; only implausibly long profile strings
            // (store types, country) can still overflow, and then valid JSON is returned with engagement intact.
            return withoutDescriptionJson
        }

        // JSON escaping only ever makes a character serialize to itself or longer, never shorter, so dropping the
        // last `overflow` raw characters always removes at least `overflow` serialized characters.
        val overflow = serialize(data).length - maxChars
        val trimmedDescription = description.dropLast(overflow.coerceIn(0, description.length))
        val trimmed = serialize(data.copy(signupStoreDescription = trimmedDescription.takeIf { it.isNotEmpty() }))
        return if (trimmed.length <= maxChars) trimmed else withoutDescriptionJson
    }

    private fun List<PreSignUpActivity>.boundedNewestFirst(): List<PreSignUpActivity> {
        return map { it.copy(searchTerm = it.searchTerm?.take(MAX_ACTIVITY_FIELD_CHARS)) }
            .sortedByDescending { it.createdAt?.seconds ?: 0 }
    }
}
