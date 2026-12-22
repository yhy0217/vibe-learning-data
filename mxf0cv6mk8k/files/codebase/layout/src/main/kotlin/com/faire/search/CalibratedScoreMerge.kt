package com.faire.search

internal object CalibratedScoreMerge {
    /**
     * Merges multiple ranked lists into a deduped list ordered by calibrated score (descending),
     * tie-breaking by round-robin position. [scoresByList] is parallel to [lists]; a product
     * appearing in more than one list takes its highest score. Falls back to pure round-robin
     * when any entry in [scoresByList] is empty.
     */
    fun <T, K> merge(
        lists: List<List<T>>,
        keySelector: (T) -> K,
        scoresByList: List<Map<K, Double>>,
    ): List<T> {
        // Build the round-robin order first and use it as the tie-breaker. Because round-robin
        // interleaves picks across sub-requests, the relative order within a tied score bucket
        // reflects each sub-request's turn in the interleave — so on average every sub-request
        // has an equal chance of winning a tie, rather than the first request always winning.
        // sortedByDescending below is stable, so it preserves this round-robin order within ties.
        val roundRobinOrder = RoundRobinMerge.merge(lists, keySelector)
        if (scoresByList.any { it.isEmpty() }) return roundRobinOrder

        val maxScoreByKey = mutableMapOf<K, Double>()
        for (perList in scoresByList) {
            for ((key, score) in perList) {
                maxScoreByKey.merge(key, score, ::maxOf)
            }
        }
        return roundRobinOrder.sortedByDescending {
            maxScoreByKey[keySelector(it)] ?: Double.NEGATIVE_INFINITY
        }
    }
}
