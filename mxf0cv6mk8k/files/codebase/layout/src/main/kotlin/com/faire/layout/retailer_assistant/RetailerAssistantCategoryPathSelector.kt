package com.faire.layout.retailer_assistant

private const val PATH_SEPARATOR = '|'

internal object RetailerAssistantCategoryPathSelector {
    /**
     * Picks one of the category paths a taxonomy type sits under: the deepest, because it is the most specific, and
     * the alphabetically first of the deepest, so the same product gets the same path on every request.
     */
    fun select(pathIdentifiers: Collection<String>): String? {
        val paths = pathIdentifiers.filter { it.isNotBlank() }
        val maxDepth = paths.maxOfOrNull(::depth) ?: return null

        return paths.filter { depth(it) == maxDepth }.min()
    }

    private fun depth(path: String): Int = path.count { it == PATH_SEPARATOR }
}
