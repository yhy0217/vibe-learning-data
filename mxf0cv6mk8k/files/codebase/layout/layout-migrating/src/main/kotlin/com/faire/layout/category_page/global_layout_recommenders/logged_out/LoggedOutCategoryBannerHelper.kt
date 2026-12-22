package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.api.ApiException.Companion.badRequest
import com.faire.category.CategoryTree
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023
import com.faire.layout.category_page.constants.RetailerCategoryPageLayoutConstants.RETAILER_CATEGORY_PAGE_IDENTIFIERS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.NEW_PRODUCT_PAGE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C1_LEVEL = 1
private const val NEW_PRODUCTS_C1_LEVEL = 2
private const val C2_LEVEL = 2
private const val NEW_PRODUCTS_C2_LEVEL = 3
private const val C3_LEVEL = 3

@Singleton
class LoggedOutCategoryBannerHelper @Inject internal constructor(
    private val settings: Settings,
) {
    fun isC1BannerVisible(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Boolean {
        val category = findCategory(context, request) ?: return false

        val level = if (request.pageType == NEW_PRODUCT_PAGE) NEW_PRODUCTS_C1_LEVEL else C1_LEVEL
        return category.isProductBased == true && category.treeLevel != null && category.treeLevel!! == level
    }

    fun isC1C2BannerVisible(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Boolean {
        val category = findCategory(context, request) ?: return false

        val maxLevel = if (request.pageType == NEW_PRODUCT_PAGE) NEW_PRODUCTS_C2_LEVEL else C2_LEVEL
        return category.isProductBased == true && category.treeLevel != null && category.treeLevel!! <= maxLevel
    }

    fun isC2AndDeeperBannerVisible(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Boolean {
        val category = findCategory(context, request) ?: return false

        val minLevel = if (request.pageType == NEW_PRODUCT_PAGE) NEW_PRODUCTS_C2_LEVEL else C2_LEVEL
        return category.isProductBased == true && category.treeLevel != null && category.treeLevel!! >= minLevel
    }

    fun isGeneralC2OrC3Page(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Boolean {
        val pathIdentifier = request.pathIdentifier ?: return false
        return isGeneralC2Page(pathIdentifier, context.categoryTree) ||
            isGeneralC3HeroPage(context, request)
    }

    fun isGeneralC3HeroPage(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Boolean {
        return resolveGeneralC3HeroPage(context, request, recordAssignment = false)
    }

    fun isGeneralC3HeroPageAndRecordAssignment(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Boolean {
        return resolveGeneralC3HeroPage(context, request, recordAssignment = true)
    }

    fun isGeneralC2Page(
        pathIdentifier: String,
        categoryTree: CategoryTree,
    ): Boolean {
        if (!isValidC1(pathIdentifier)) {
            return false
        }
        return categoryTree.generalSecondLevelPathIdentifiers().contains(pathIdentifier)
    }

    fun isGeneralC3Page(
        pathIdentifier: String,
        productType: String?,
        categoryTree: CategoryTree,
    ): Boolean {
        if (!isValidC1(pathIdentifier) || productType != null) {
            return false
        }
        val category = categoryTree.findCategoryByPathIdentifier(pathIdentifier) ?: return false
        return category.treeLevel == C3_LEVEL && category.nodeDataType == Category.NodeDataType.CATEGORY
    }

    fun isProductTypePage(
        pathIdentifier: String,
        productType: String?,
        categoryTree: CategoryTree,
    ): Boolean {
        if (!isValidC1(pathIdentifier) || productType == null) {
            return false
        }
        val category = categoryTree.findCategoryByPathIdentifier(pathIdentifier) ?: return false
        return category.treeLevel == C3_LEVEL && category.nodeDataType == Category.NodeDataType.CATEGORY
    }

    fun findC4Category(
        pathIdentifier: String,
        categoryTree: CategoryTree,
    ): Category? {
        if (!isValidC1(pathIdentifier)) {
            return null
        }
        return categoryTree.findC4CategoryByPathIdentifier(pathIdentifier)
    }

    fun isC4HeroProductGridEnabledAndRecordAssignment(context: LayoutCompilerContext): Boolean {
        return settings.getAndRecordAssignment(context.sessionData, ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023)
    }

    private fun resolveGeneralC3HeroPage(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
        recordAssignment: Boolean,
    ): Boolean {
        val pathIdentifier = request.pathIdentifier ?: return false
        if (!isGeneralC3Page(pathIdentifier, request.productType, context.categoryTree)) {
            return false
        }
        return if (recordAssignment) {
            settings.getAndRecordAssignment(context.sessionData, ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)
        } else {
            settings.get(context.sessionData, ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)
        }
    }

    private fun isValidC1(pathIdentifier: String): Boolean {
        return RETAILER_CATEGORY_PAGE_IDENTIFIERS.contains(pathIdentifier.substringBefore("|"))
    }

    private fun findCategory(
        context: LayoutCompilerContext,
        request: CategoryPageLayoutRequest,
    ): Category? {
        val pathIdentifier = request.pathIdentifier ?: throw badRequest("pathIdentifier is required")
        return context.navigationTree.findCategoryByNavigationPath(pathIdentifier)
    }
}
