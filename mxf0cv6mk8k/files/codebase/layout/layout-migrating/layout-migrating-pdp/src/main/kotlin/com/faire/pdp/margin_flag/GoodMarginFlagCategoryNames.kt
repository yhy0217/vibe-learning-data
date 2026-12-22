package com.faire.pdp.margin_flag

import com.faire.category.CategoryTreeService
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Looks up a category's display name in the session's locale, or null when the category tree doesn't have it. */
internal interface GoodMarginFlagCategoryNames {
    fun localizedName(categoryPath: String): String?
}

@Singleton
internal class CategoryTreeGoodMarginFlagCategoryNames @Inject constructor(
    private val categoryTreeService: CategoryTreeService,
) : GoodMarginFlagCategoryNames {
    override fun localizedName(categoryPath: String): String? {
        return categoryTreeService.getDefaultTree()
            .findGeneralCategoryByPathIdentifier(categoryPath)
            ?.name
            ?.takeIf { it.isNotBlank() }
    }
}
