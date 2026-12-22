@file:TagProductArea(ProductArea.TAXONOMY)

package com.faire.catalogs.category_tree.service

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import org.apache.commons.text.WordUtils

/**
 * Resolves a product taxonomy type to its Faire category path (e.g. C1 > C2 > C3 or
 * C1 > ... > C_N), using the replicated category tree in catalogs.
 */
object ProductFaireCategoryPathResolver {
    private val WHITESPACE = " \t\n\r".toCharArray()
    private val INITCAP_DELIMITERS = WHITESPACE + "!?@\"^#$&~_,.:;+-*%/|\\[](){}<>".toCharArray()

    data class Resolution(
        val categoryPath: C1ToLeafCategoryInfo,
        val taxonomyPathIdentifier: String,
    ) {
        fun formatFaireCategoryPath(): String = formatCategoryPath(categoryPath.names)
    }

    fun buildCategoryPath(session: ReadSession, leafNode: DbCatalogCategoryTreeNode): List<String> {
        val names = mutableListOf<String>()
        var current: DbCatalogCategoryTreeNode? = leafNode
        while (current != null) {
            names.add(getCanonicalName(session, current))
            current = current.parentNodeToken?.let { CategoryTreeNodeQueries.findByToken(session, it) }
        }
        names.reverse()
        return names
    }

    /**
     * Resolves to the deepest category the taxonomy type is linked to. Callers that are not yet permitted to use
     * deep nodes pass the depth they support as [maxTreeLevel]; a null value considers every linked category.
     */
    fun resolveForTaxonomyType(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        maxTreeLevel: Int? = null,
    ): Resolution? {
        val linkedCategories = CatalogCategoryQueries.getCategoryTreeNodesForTaxonomyType(
            session,
            taxonomyTypeToken,
        ).filter { maxTreeLevel == null || it.treeLevel <= maxTreeLevel }
        val deepestTreeLevel = linkedCategories.maxOfOrNull { it.treeLevel } ?: return null
        val leafCategory = linkedCategories
            .filter { it.treeLevel == deepestTreeLevel }
            .minByOrNull { it.pathIdentifier }
            ?: return null

        return Resolution(
            categoryPath = C1ToLeafCategoryInfo.fromLeafNode(session, leafCategory),
            taxonomyPathIdentifier = leafCategory.pathIdentifier,
        )
    }

    fun formatCategoryPath(categoryNames: List<String>, separator: String = FAIRE_CATEGORY_PATH_SEPARATOR): String {
        return categoryNames.joinToString(separator)
    }

    /**
     * Returns the canonical name for the category, mirroring the backend's normalization:
     * 1. Prefer uniqueDisplayName over displayName (for disambiguation)
     * 2. Normalize stylized apostrophes
     * 3. Apply INITCAP capitalization (matching Snowflake/CDM canonical table)
     */
    fun getCanonicalName(session: ReadSession, categoryTreeNode: DbCatalogCategoryTreeNode): String {
        val localizedData = CategoryTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
            session,
            categoryTreeNode.token,
            LocaleKey.ENGLISH,
        )
        val name = localizedData?.uniqueDisplayNameTranslation?.text
            ?: localizedData?.displayNameTranslation?.text
            ?: categoryTreeNode.englishDisplayName
        return WordUtils.capitalizeFully(name.replace('’', '\''), *INITCAP_DELIMITERS)
    }

    private const val FAIRE_CATEGORY_PATH_SEPARATOR = " > "
}
