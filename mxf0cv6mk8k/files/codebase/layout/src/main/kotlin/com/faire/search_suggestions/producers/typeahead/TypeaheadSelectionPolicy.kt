package com.faire.search_suggestions.producers.typeahead

import com.faire.proto.data.SearchSuggestionItem
import com.faire.search_suggestions.producers.typeahead.IndependentBrandCapGate.MAX_RECENT_AND_QUERY_SUGGESTIONS
import com.faire.suggestions.SuggestionCandidateKey

/**
 * How many query pills may be displayed, given the recents and brands already selected.
 *
 * Resolved before the query pills are built, because building them spends the capped image budget.
 * When the independent brand cap is on, recents and queries get their own combined budget so brands
 * no longer consume it; otherwise all three share [maxResults].
 */
internal object TypeaheadQuerySlotResolver {
    fun resolve(
        selectedRecentCount: Int,
        selectedBrandCount: Int,
        maxResults: Int,
        independentBrandCap: Boolean,
    ): Int {
        val budget = if (independentBrandCap) {
            minOf(maxResults, MAX_RECENT_AND_QUERY_SUGGESTIONS) - selectedRecentCount
        } else {
            maxResults - selectedBrandCount - selectedRecentCount
        }
        return minOf(TypeaheadPillsProducer.MAX_QUERY_SUGGESTIONS_IN_RESULTS, budget)
    }
}

/**
 * Chooses what displays and in what order, once per-source slots are spent.
 *
 * [Legacy] reproduces today's split UX exactly and ignores scores. [Heterogeneous] merges everything
 * into one list ordered by SageMaker ranker score, brands after queries, and keeps [maxResults]; it
 * can apply per-type ceilings inside that cut without backfilling dropped slots.
 * [FlattenedControl] is the SageMaker-failure fallback for heterogeneous mode: control caps and source
 * order in one list, brands appended, no Brands header. Callers share the same inputs so they do not
 * branch.
 */
internal sealed interface TypeaheadSelectionPolicy {
    fun select(
        recents: List<SearchSuggestionItem>,
        brands: List<SearchSuggestionItem>,
        queries: List<SearchSuggestionItem>,
        retrieved: List<TypeaheadCandidate>,
        maxResults: Int,
        scores: Map<SuggestionCandidateKey, Double>,
    ): TypeaheadSelection

    /** Displays only what the per-source caps already chose, in source order, ignoring scores. */
    object Legacy : TypeaheadSelectionPolicy {
        override fun select(
            recents: List<SearchSuggestionItem>,
            brands: List<SearchSuggestionItem>,
            queries: List<SearchSuggestionItem>,
            retrieved: List<TypeaheadCandidate>,
            maxResults: Int,
            scores: Map<SuggestionCandidateKey, Double>,
        ): TypeaheadSelection = TypeaheadSelection(
            mainItems = recents + queries,
            brandItems = brands,
            needsRawQueryFallback = recents.isEmpty() && queries.isEmpty() && brands.isEmpty(),
        )
    }

    /**
     * Control caps and source order, flattened into [TypeaheadSelection.mainItems]: recents, then
     * queries, then brands. Used when heterogeneous ranking is on but SageMaker scoring failed.
     */
    object FlattenedControl : TypeaheadSelectionPolicy {
        override fun select(
            recents: List<SearchSuggestionItem>,
            brands: List<SearchSuggestionItem>,
            queries: List<SearchSuggestionItem>,
            retrieved: List<TypeaheadCandidate>,
            maxResults: Int,
            scores: Map<SuggestionCandidateKey, Double>,
        ): TypeaheadSelection = TypeaheadSelection(
            mainItems = (recents + queries + brands).take(maxResults),
            brandItems = listOf(),
            needsRawQueryFallback = recents.isEmpty() && queries.isEmpty() && brands.isEmpty(),
        )
    }

    /** Lets the whole retrieved pool compete, so a candidate past its source's cap can win a slot. */
    object Heterogeneous : TypeaheadSelectionPolicy {
        override fun select(
            recents: List<SearchSuggestionItem>,
            brands: List<SearchSuggestionItem>,
            queries: List<SearchSuggestionItem>,
            retrieved: List<TypeaheadCandidate>,
            maxResults: Int,
            scores: Map<SuggestionCandidateKey, Double>,
        ): TypeaheadSelection = select(
            recents = recents,
            brands = brands,
            queries = queries,
            retrieved = retrieved,
            maxResults = maxResults,
            scores = scores,
            postRankingTypeCaps = null,
        )

        /**
         * Same mixed ranking as [select]. When [postRankingTypeCaps] is set, each type in the
         * [maxResults] cut is truncated to its cap by model rank, without backfilling from below the cut.
         */
        fun select(
            recents: List<SearchSuggestionItem>,
            brands: List<SearchSuggestionItem>,
            queries: List<SearchSuggestionItem>,
            retrieved: List<TypeaheadCandidate>,
            maxResults: Int,
            scores: Map<SuggestionCandidateKey, Double>,
            postRankingTypeCaps: TypeaheadHeteroPostRankingTypeCaps?,
        ): TypeaheadSelection {
            // Unscored sorts last; a positive Double.MIN_VALUE default would not.
            fun scoreOf(candidate: TypeaheadCandidate): Double =
                scores[candidate.key] ?: Double.NEGATIVE_INFINITY

            val keptBrands = mutableSetOf<SuggestionCandidateKey>()
            val keptTexts = mutableSetOf<String>()
            // Priority before score: near-identical text reaches the ranker as different strings, so
            // scores compare embeddings, not quality. Indices, since repeated text shares a key.
            val survivingIndices = retrieved.withIndex()
                .sortedWith(
                    compareBy<IndexedValue<TypeaheadCandidate>> { it.value.sourcePriority }
                        .thenByDescending { scoreOf(it.value) },
                )
                .filter { (_, candidate) ->
                    if (candidate.isBrand) {
                        keptBrands.add(candidate.key)
                    } else {
                        keptTexts.add(candidate.dedupeKey)
                    }
                }
                .mapTo(mutableSetOf()) { it.index }
            val ranked = retrieved.withIndex()
                .filter { it.index in survivingIndices }
                .sortedByDescending { scoreOf(it.value) }
                .map { it.value }
            val unconstrainedTopK = ranked.take(maxResults)
            val selected = if (postRankingTypeCaps != null) {
                applyPostRankingTypeCaps(unconstrainedTopK, postRankingTypeCaps)
            } else {
                unconstrainedTopK
            }
            val displayed = selected.sortedBy { it.isBrand }
            return TypeaheadSelection(
                mainItems = displayed.map { it.item },
                brandItems = listOf(),
                needsRawQueryFallback = displayed.isEmpty(),
            )
        }

        /**
         * Walks the unconstrained [maxResults] cut in model-rank order and keeps a candidate only
         * while its type is under the cap. Later candidates of an over-cap type are dropped; nothing
         * from below the cut is pulled in.
         */
        private fun applyPostRankingTypeCaps(
            unconstrainedTopK: List<TypeaheadCandidate>,
            caps: TypeaheadHeteroPostRankingTypeCaps,
        ): List<TypeaheadCandidate> {
            val recentCap = caps.recentSearchCap.coerceAtLeast(0)
            val queryCap = caps.querySuggestionCap.coerceAtLeast(0)
            val brandCap = caps.brandCap.coerceAtLeast(0)
            var recentKept = 0
            var queryKept = 0
            var brandKept = 0
            return unconstrainedTopK.filter { candidate ->
                when {
                    candidate.isRecentSearch -> {
                        if (recentKept < recentCap) {
                            recentKept++
                            true
                        } else {
                            false
                        }
                    }
                    candidate.isBrand -> {
                        if (brandKept < brandCap) {
                            brandKept++
                            true
                        } else {
                            false
                        }
                    }
                    else -> {
                        if (queryKept < queryCap) {
                            queryKept++
                            true
                        } else {
                            false
                        }
                    }
                }
            }
        }
    }
}

/**
 * [needsRawQueryFallback] asks the caller to render the raw typed query as the sole suggestion,
 * rather than having the policy build a pill itself.
 */
internal data class TypeaheadSelection(
    val mainItems: List<SearchSuggestionItem>,
    val brandItems: List<SearchSuggestionItem>,
    val needsRawQueryFallback: Boolean,
)

/** Per-type ceilings applied inside the unconstrained heterogeneous top-k. */
internal data class TypeaheadHeteroPostRankingTypeCaps(
    val recentSearchCap: Int,
    val querySuggestionCap: Int,
    val brandCap: Int,
)
