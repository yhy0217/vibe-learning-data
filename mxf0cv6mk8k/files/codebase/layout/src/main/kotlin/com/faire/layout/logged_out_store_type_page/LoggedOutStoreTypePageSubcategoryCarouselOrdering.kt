package com.faire.layout.logged_out_store_type_page

import com.faire.category.CategoryTree
import com.faire.core.protos.isSpecialNodeBySuffix
import com.faire.proto.data.Category

private const val C1_LEVEL_KEY = "C1"
private const val C2_LEVEL_KEY = "C2"
private const val C2_TREE_LEVEL = 2
private const val PATH_IDENTIFIER_SEPARATOR = '|'

/**
 * Pure ordering helper for [LoggedOutStoreTypePageSubcategoryCarouselRecommender]. Kept separate so it
 * can be unit-tested without spinning up the recommender's collaborators.
 *
 * The `nux_google_store_type_to_category_mapping` Dynamo table stores each category's own **urlId**
 * (`Food & Drink` for a C1, `Snacks` for a C2), not a `|`-joined navigation path and not a category path
 * identifier (`food_drink|snacks`). `C1` values resolve through [CategoryTree.findCategoryByNavigationPath];
 * see [orderedC2Candidates] for how `C2` values resolve. All matching/dedup is done on the resolved
 * category's canonical [Category.pathIdentifier].
 */
internal object LoggedOutStoreTypePageSubcategoryCarouselOrdering {
    /**
     * Returns the full ordered, deduped C2 candidate pool for the subcategory carousel:
     *
     * 1. Dynamo-ranked C2s under [topC1Category], then the remaining top-C1 children in nav-tree order
     *    (preserving the original single-C1 carousel composition).
     * 2. Dynamo-ranked C2s under OTHER C1s, in Dynamo rank order. These are curated for the store type
     *    but are not children of the top C1.
     * 3. C2 children of the remaining Dynamo-ranked C1s (second-ranked C1 first), each C1's children in
     *    nav-tree order.
     *
     * Each `C2` urlId is matched case-insensitively against every tree-level-2 category via
     * [CategoryTree.findGeneralCategoriesAtTreeLevelByUrlId]. A urlId is not unique across C1s (e.g.
     * `Accessories`), so among several matches the one under [topC1Category] wins, then the one under the
     * highest-ranked other mapped C1, then the first in nav-tree order. Entries that match no C2 or that are
     * landing-page pseudo-nodes (`*|new_arrivals`, `*|new_products`, `*|ecofriendly`) are dropped.
     * Candidates are deduped across all steps by lowercased canonical path identifier. The caller's
     * per-tile image/CTA filter still applies downstream, so the later steps only surface when the top C1
     * cannot fill the carousel on its own — keeping at least five unique C2s available whenever the store
     * type's mapped categories can supply them.
     */
    fun orderedC2Candidates(
        navigationTree: CategoryTree,
        topC1Category: Category,
        categoriesByLevel: Map<String, List<String>>,
    ): List<Category> {
        val ordered = mutableListOf<Category>()
        val seen = mutableSetOf<String>()

        val remainingC1Categories = remainingC1Categories(navigationTree, categoriesByLevel, topC1Category)
        val mappedC1PathIdentifiers = (listOf(topC1Category) + remainingC1Categories)
            .mapNotNull { it.pathIdentifier?.lowercase() }
        val rankedC2Categories = trimmedNonBlankEntries(categoriesByLevel, C2_LEVEL_KEY)
            .mapNotNull { c2UrlId ->
                navigationTree.findGeneralCategoriesAtTreeLevelByUrlId(C2_TREE_LEVEL, c2UrlId)
                    .minByOrNull { mappedC1Rank(it, mappedC1PathIdentifiers) }
            }
            .filterNot { it.isSpecialNodeBySuffix() }

        // Step 1: Dynamo-ranked C2s under the top C1, then the remaining top-C1 children in nav-tree order.
        val topC1ChildPathIdentifiers = topC1Category.subCategories
            .mapNotNullTo(mutableSetOf()) { it.pathIdentifier?.lowercase() }
        rankedC2Categories
            .filter { it.pathIdentifier?.lowercase() in topC1ChildPathIdentifiers }
            .forEach { appendIfUnseen(it, ordered, seen) }
        topC1Category.subCategories
            .filterNot { it.isSpecialNodeBySuffix() }
            .forEach { appendIfUnseen(it, ordered, seen) }

        // Step 2: Dynamo-ranked C2s under other C1s, in Dynamo rank order.
        for (rankedC2Category in rankedC2Categories) { appendIfUnseen(rankedC2Category, ordered, seen) }

        // Step 3: C2 children of the remaining mapped C1s, each C1's children in nav-tree order.
        for (c1Category in remainingC1Categories) {
            c1Category.subCategories
                .filterNot { it.isSpecialNodeBySuffix() }
                .forEach { appendIfUnseen(it, ordered, seen) }
        }

        return ordered
    }

    /**
     * Resolves the mapped C1 urlIds to categories, dropping [topC1Category] by canonical path
     * identifier. Matching on identity (rather than positionally dropping the first entry) is what keeps
     * the top C1 out: it is chosen upstream by `GoogleStoreTypeTopC1Resolver`, which skips mapped C1s that are
     * not on the tree and so need not pick the first element of the `C1` list, and a duplicate entry for the same C1
     * must not slip its children back in. The top C1's own children are already emitted by step 1.
     */
    private fun remainingC1Categories(
        navigationTree: CategoryTree,
        categoriesByLevel: Map<String, List<String>>,
        topC1Category: Category,
    ): List<Category> {
        val topC1PathIdentifier = topC1Category.pathIdentifier?.lowercase()
        return trimmedNonBlankEntries(categoriesByLevel, C1_LEVEL_KEY)
            .mapNotNull { navigationTree.findCategoryByNavigationPath(it) }
            .filterNot { it.pathIdentifier?.lowercase() == topC1PathIdentifier }
    }

    private fun mappedC1Rank(category: Category, mappedC1PathIdentifiers: List<String>): Int {
        val c1PathIdentifier = category.pathIdentifier?.substringBefore(PATH_IDENTIFIER_SEPARATOR)?.lowercase()
        val rank = mappedC1PathIdentifiers.indexOf(c1PathIdentifier)
        return if (rank >= 0) rank else Int.MAX_VALUE
    }

    private fun trimmedNonBlankEntries(categoriesByLevel: Map<String, List<String>>, levelKey: String): List<String> {
        return categoriesByLevel[levelKey]
            .orEmpty()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    }

    private fun appendIfUnseen(category: Category, ordered: MutableList<Category>, seen: MutableSet<String>) {
        val canonicalPathIdentifier = category.pathIdentifier ?: return
        if (seen.add(canonicalPathIdentifier.lowercase())) {
            ordered.add(category)
        }
    }
}
