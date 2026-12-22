package com.faire.seo

class RecordingProductTypeFilterKeyResolver(
    var filterKey: String? = null,
) : ProductTypeFilterKeyResolver {
    val invocations = mutableListOf<Pair<String, String>>()

    override fun resolveFilterKeyForCategory(navigationPath: String, productTypeSlug: String): String? {
        invocations += navigationPath to productTypeSlug
        return filterKey
    }

    fun clearInvocationsAndFilterKey() {
        invocations.clear()
        filterKey = null
    }
}
