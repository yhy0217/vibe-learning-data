package com.faire.layout

import com.faire.browse.CoreBrowseModule
import com.faire.browse.algotorial.LayoutNavigationTreeAlgotorialTriggerCache
import com.faire.browse.algotorial.NavigationTreeNodeAlgotorialTriggerCache
import com.faire.categories.LayoutActiveCriteriaWithLinkedNodesProvider
import com.faire.categories.LayoutCachedNavigationTreeNodesProvider
import com.faire.categories.LayoutFaireCategoryTreeProvider
import com.faire.categories.LayoutFaireSourceRetailerEligibilityDataLoader
import com.faire.categories.LayoutPersonalizedCategoriesProvider
import com.faire.categories.LayoutWarehouseSaleEligibilityDataLoader
import com.faire.category.ApparelPreorderableCategoryUtils
import com.faire.category.CategoryPageNavigationTreeProvider
import com.faire.category.CoreCategoryTreeModule
import com.faire.category.CoreCategoryTreeNavigationCriteriaModule
import com.faire.category.FaireCategoryTreeProvider
import com.faire.category.LayoutBrandProductCategoryFetcherDataLoader
import com.faire.category.LayoutSubcategoryImageEntityResolver
import com.faire.category.PersonalizedCategoriesProvider
import com.faire.category.SubcategoryImageEntityResolver
import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.category.navigation.ActiveCriteriaWithLinkedNodesProvider
import com.faire.category.navigation.CachedNavigationTreeNodesProvider
import com.faire.category.navigation.FaireSourceRetailerEligibilityDataLoader
import com.faire.category.navigation.FeaturedCategoryToHeaderMatcher
import com.faire.category.navigation.LayoutNavigationTreeService
import com.faire.category.navigation.NavigationTreeService
import com.faire.category.navigation.RealCategoryPageNavigationTreeProvider
import com.faire.category.navigation.RealFeaturedCategoryToHeaderMatcher
import com.faire.category.navigation.WarehouseSaleEligibilityDataLoader
import com.faire.core.misk.inject.KAbstractModule
import com.faire.enrichment.products.CategoryShowVerticalTileChecker
import com.faire.layout.attributes.LayoutCategoryAttributeCache
import com.faire.layout.attributes.LayoutEcoFriendlyAttributeCache
import com.faire.layout.attributes.LayoutFilterableAttributeCategoryCache
import com.faire.layout.retailers.category.LayoutRetailerCategoryDataLoader
import com.faire.navigation.CoreNavigationExperimentModule
import com.faire.recommendations.LayoutPreorderableCategoryUtils
import com.faire.retailers.category.RetailerCategoryProvider
import com.faire.search.attributes.FilterableAttributeCategoryCache
import com.faire.taxonomy.CategoryAttributeCache
import com.faire.taxonomy.EcoFriendlyAttributeCache
import com.google.inject.Provides
import jakarta.inject.Singleton

object LayoutCategoriesModule : KAbstractModule() {
    override fun configure() {
        install(CoreCategoryTreeModule)
        install(CoreCategoryTreeNavigationCriteriaModule)
        install(CoreNavigationExperimentModule)

        bind<NavigationTreeService>().to<LayoutNavigationTreeService>()
        bind<FeaturedCategoryToHeaderMatcher>().to<RealFeaturedCategoryToHeaderMatcher>()
        bind<CachedNavigationTreeNodesProvider>().to<LayoutCachedNavigationTreeNodesProvider>()
        bind<PersonalizedCategoriesProvider>().to<LayoutPersonalizedCategoriesProvider>()
        bind<ApparelPreorderableCategoryUtils>().to<LayoutPreorderableCategoryUtils>()
        bind<FaireCategoryTreeProvider>().to<LayoutFaireCategoryTreeProvider>()
        bind<RetailerCategoryProvider.DataLoader>().to<LayoutRetailerCategoryDataLoader>()
        bind<CategoryPageNavigationTreeProvider>().to<RealCategoryPageNavigationTreeProvider>()
        install(CoreBrowseModule)

        bind<ActiveCriteriaWithLinkedNodesProvider>().to<LayoutActiveCriteriaWithLinkedNodesProvider>()
        bind<NavigationTreeNodeAlgotorialTriggerCache>().to<LayoutNavigationTreeAlgotorialTriggerCache>()
        bind<TaxonomyTypeCategoryFetcher.DataLoader>().to<LayoutBrandProductCategoryFetcherDataLoader>()
        bind<WarehouseSaleEligibilityDataLoader>().to<LayoutWarehouseSaleEligibilityDataLoader>()
        bind<FaireSourceRetailerEligibilityDataLoader>().to<LayoutFaireSourceRetailerEligibilityDataLoader>()

        bind<FilterableAttributeCategoryCache>().to<LayoutFilterableAttributeCategoryCache>()
        bind<CategoryAttributeCache>().to<LayoutCategoryAttributeCache>()
        bind<EcoFriendlyAttributeCache>().to<LayoutEcoFriendlyAttributeCache>()
        bind<SubcategoryImageEntityResolver>().to<LayoutSubcategoryImageEntityResolver>()
    }

    @Provides
    @Singleton
    internal fun provideCategoryShowVerticalTileChecker(
        navigationTreeService: NavigationTreeService,
    ): CategoryShowVerticalTileChecker = LayoutCategoryShowVerticalTileChecker {
        navigationTreeService.getTree()
    }
}
