package com.faire.layout.page_template

import com.faire.category.CategoryTree
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.page_template.PageTemplates.PageTemplate
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Selects the appropriate page template based on the page number and category.
 */
@Singleton
internal class PageTemplateSelector @Inject internal constructor(
    // Using named providers instead of multi binding because multi bindings cannot be overridden for tests
    // Tests override these with templates with smaller page sizes.
    @Named("searchPageTemplates") private val searchPageTemplates: PageTemplates<*>,
    @Named("mAppSearchPageTemplates") private val mAppSearchPageTemplates: PageTemplates<*>,
    @Named("taxonomyCategoryPageTemplates") private val taxonomyCategoryPageTemplates: PageTemplates<*>,
    @Named("taxonomyCategoryPageSidebarCollapsedTemplates")
    private val taxonomyCategoryPageSidebarCollapsedTemplates: PageTemplates<*>,
    @Named("mAppCategoryPageTemplates")
    private val mobileAppCategoryPageTemplates: PageTemplates<*>,
    @Named("mAppBrandFirstCategoryPageTemplates")
    private val mobileAppBrandFirstCategoryPageTemplates: PageTemplates<*>,
    @Named("faireSourcePageTemplates")
    private val faireSourcePageTemplates: PageTemplates<*>,
    @Named("faireSourcePageTemplatesV2")
    private val faireSourcePageTemplatesV2: PageTemplates<*>,
    @Named("reorderHubPageTemplates")
    private val reorderHubPageTemplates: PageTemplates<*>,
    @Named("findSimilarPageTemplates")
    private val findSimilarPageTemplates: PageTemplates<*>,
    @Named("mAppFindSimilarPageTemplates")
    private val mAppFindSimilarPageTemplates: PageTemplates<*>,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getTemplate(
        pageNumber: Int,
        categoryPathIdentifier: String? = null,
        navigationTree: CategoryTree? = null,
        requestInformation: RequestInformation?,
        isFindSimilar: Boolean = false,
        useExpandedTemplate: Boolean? = null,
    ): PageTemplateData {
        val isFaireSourceHub = CatNavPageResolver.isFaireSourceHubPath(categoryPathIdentifier)
        val isReorderHub = CatNavPageResolver.isReorderHubPath(categoryPathIdentifier)
        val isApp = CatNavPageResolver.isMobileApp(requestInformation)

        val isBrand by lazy { CatNavPageResolver.isBrandCategory(categoryPathIdentifier, navigationTree) }

        val pageTemplates = when {
            isApp && isFindSimilar -> mAppFindSimilarPageTemplates
            isFindSimilar -> findSimilarPageTemplates
            categoryPathIdentifier == null && isApp -> mAppSearchPageTemplates
            categoryPathIdentifier == null -> searchPageTemplates
            isReorderHub -> reorderHubPageTemplates
            isApp && isBrand -> if (isSmallBrandTilesMigrationEnabled()) {
                mobileAppCategoryPageTemplates
            } else {
                mobileAppBrandFirstCategoryPageTemplates
            }
            isApp -> mobileAppCategoryPageTemplates
            isFaireSourceHub -> if (useExpandedTemplate == true) {
                faireSourcePageTemplatesV2
            } else {
                faireSourcePageTemplates
            }
            else -> taxonomyCategoryPageSidebarCollapsedTemplates
        }

        return PageTemplateData(
            template = pageTemplates.getPageTemplate(pageNumber),
            offset = pageTemplates.getPageOffset(pageNumber),
        )
    }

    fun getEmptyTemplate(
        pageNumber: Int,
    ): PageTemplate<*> {
        val isApp = requestInformationProvider.getOrThrow().isMobileApp
        val pageTemplates = if (isApp) {
            // mApp search and category pages have same template, but the empty page is different for page 1 and other pages.
            mAppSearchPageTemplates
        } else {
            // Product search, hub and category pages have the same empty page template.
            taxonomyCategoryPageTemplates
        }
        return pageTemplates.getEmptyPageTemplate(pageNumber)
    }

    private fun isSmallBrandTilesMigrationEnabled(): Boolean {
        return RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?.let { settings.get(it, APP_SMALL_BRAND_TILES_MIGRATION_261022) }
            ?: false
    }

    data class PageTemplateData(
        val template: PageTemplate<*>,
        val offset: Int,
    )
}
