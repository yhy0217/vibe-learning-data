package com.faire.search

internal object RoundRobinMerge {
    fun <T, K> merge(
        lists: List<List<T>>,
        keySelector: (T) -> K,
    ): List<T> {
        val seen = mutableSetOf<K>()
        val iterators = lists.map { it.iterator() }
        return buildList {
            var hasNext = true
            while (hasNext) {
                hasNext = false
                for (iterator in iterators) {
                    while (iterator.hasNext()) {
                        val item = iterator.next()
                        if (seen.add(keySelector(item))) {
                            add(item)
                            break
                        }
                    }
                    hasNext = hasNext || iterator.hasNext()
                }
            }
        }
    }
}
