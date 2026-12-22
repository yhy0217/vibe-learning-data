package com.faire.catalogs.category_tree

import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo

fun C1ToLeafCategoryInfo.Companion.createTestCategoryInfo(vararg names: String): C1ToLeafCategoryInfo {
    val effectiveNames = if (names.isEmpty()) listOf("") else names.toList()
    return C1ToLeafCategoryInfo(effectiveNames)
}
