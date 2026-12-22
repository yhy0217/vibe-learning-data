package com.faire.catalogs.category_tree.service

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.persistence.ReadSession

class C1ToLeafCategoryInfo internal constructor(val names: List<String>) {
    fun toDisplayString(): String = ProductFaireCategoryPathResolver.formatCategoryPath(names, separator = " / ")

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is C1ToLeafCategoryInfo) return false
        return names == other.names
    }

    override fun hashCode(): Int = names.hashCode()

    companion object {
        fun fromLeafNode(
            session: ReadSession,
            leafNode: DbCatalogCategoryTreeNode,
        ): C1ToLeafCategoryInfo {
            return C1ToLeafCategoryInfo(ProductFaireCategoryPathResolver.buildCategoryPath(session, leafNode))
        }
    }
}
