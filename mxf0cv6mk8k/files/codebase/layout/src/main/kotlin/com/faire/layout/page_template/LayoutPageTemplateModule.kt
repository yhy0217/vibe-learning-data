package com.faire.layout.page_template

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

internal object LayoutPageTemplateModule : KAbstractModule() {
    override fun configure(): Unit = Unit

    @Provides
    @Singleton
    @Named("searchPageTemplates")
    internal fun providesSearchPageTemplates(): PageTemplates<*> = ProductSearchPageTemplates()

    @Provides
    @Singleton
    @Named("mAppSearchPageTemplates")
    internal fun providesMAppSearchPageTemplates(): PageTemplates<*> = MobileAppProductSearchPageTemplates()

    @Provides
    @Singleton
    @Named("taxonomyCategoryPageTemplates")
    internal fun providesTaxonomyCategoryPageTemplate(): PageTemplates<*> = DesktopCategoryPageTemplates()

    @Provides
    @Singleton
    @Named("taxonomyCategoryPageSidebarCollapsedTemplates")
    internal fun providesTaxonomyCategoryPageSidebarCollapsedTemplate(): PageTemplates<*> =
        DesktopCategoryPageSidebarCollapsedTemplates()

    @Provides
    @Singleton
    @Named("mAppCategoryPageTemplates")
    internal fun providesMobileAppCategoryPageTemplates(): PageTemplates<*> = MobileAppCategoryPageTemplates()

    @Provides
    @Singleton
    @Named("mAppBrandFirstCategoryPageTemplates")
    internal fun providesMobileAppBrandFirstCategoryPageTemplates(): PageTemplates<*> = MobileAppBrandFirstCategoryPageTemplates()

    @Provides
    @Singleton
    @Named("faireSourcePageTemplates")
    internal fun providesFaireSourcePageTemplates(): PageTemplates<*> = FaireSourcePageTemplates()

    @Provides
    @Singleton
    @Named("faireSourcePageTemplatesV2")
    internal fun providesFaireSourcePageTemplateV2(): PageTemplates<*> = FaireSourcePageTemplatesV2()

    @Provides
    @Singleton
    @Named("reorderHubPageTemplates")
    internal fun providesReorderHubPageTemplates(): PageTemplates<*> = ReorderHubPageTemplates()

    @Provides
    @Singleton
    @Named("findSimilarPageTemplates")
    internal fun providesFindSimilarPageTemplates(): PageTemplates<*> = FindSimilarPageTemplates()

    @Provides
    @Singleton
    @Named("mAppFindSimilarPageTemplates")
    internal fun providesMobileAppFindSimilarPageTemplates(): PageTemplates<*> = MobileAppFindSimilarPageTemplates()
}
