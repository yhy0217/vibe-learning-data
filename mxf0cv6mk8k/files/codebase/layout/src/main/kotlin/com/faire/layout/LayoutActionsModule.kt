package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.actions.BatchFetchRetailerAssistantProductsAndBrandsAction
import com.faire.layout.actions.GeneratePageLayoutV3Action
import com.faire.layout.actions.GetLayoutV3Action
import com.faire.layout.actions.GetLayoutV3BrandPageAboutAction
import com.faire.layout.actions.GetLayoutV3BrandPageBannerAction
import com.faire.layout.actions.GetLayoutV3BrandPageCategoryNavigationAction
import com.faire.layout.actions.GetLayoutV3BrandPageGridAction
import com.faire.layout.actions.GetLayoutV3BrandPageHeaderAction
import com.faire.layout.actions.GetLayoutV3BrandPageLayoutAction
import com.faire.layout.actions.GetLayoutV3BrandPageSearchSuggestionsAction
import com.faire.layout.actions.GetLayoutV3BrowseTabAction
import com.faire.layout.actions.GetLayoutV3CartAction
import com.faire.layout.actions.GetLayoutV3FairePaySetupCompleteAction
import com.faire.layout.actions.GetLayoutV3FaireSourceAtcMiniShopAction
import com.faire.layout.actions.GetLayoutV3FaireSourceCheckoutInterstitialAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopBrandViewAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopPageHeaderAction
import com.faire.layout.actions.GetLayoutV3FaireSourceShopProductViewAction
import com.faire.layout.actions.GetLayoutV3FindSimilarAction
import com.faire.layout.actions.GetLayoutV3FlashSalesAction
import com.faire.layout.actions.GetLayoutV3HomepageAction
import com.faire.layout.actions.GetLayoutV3OrdersAction
import com.faire.layout.actions.GetLayoutV3PostAtcToastAction
import com.faire.layout.actions.GetLayoutV3ProductPageLayoutAction
import com.faire.layout.actions.GetLayoutV3RecommendationsLandingPageAction
import com.faire.layout.actions.GetLayoutV3RecommendationsSectionAction
import com.faire.layout.actions.GetLayoutV3ReorderHubAction
import com.faire.layout.actions.GetLayoutV3SearchPageAction
import com.faire.layout.actions.GetLayoutV3SearchRecentlyViewedAction
import com.faire.layout.actions.GetLayoutV3SearchSuggestionsEmptyPageAction
import com.faire.layout.actions.GetLayoutV3SeeMoreAction
import com.faire.layout.actions.GetLayoutV3SideCartRecommendationsAction
import com.faire.layout.actions.GetLayoutV3StoresLikeYoursPageAction
import com.faire.layout.actions.GetLayoutV3ThematicIdeaPageAction
import com.faire.layout.actions.GetLayoutV3TilesAction
import com.faire.layout.actions.GetLayoutV3TrendsAction
import com.faire.layout.actions.GetProductDetailPageAction
import com.faire.layout.actions.GetProductPromoMessagesAction
import com.faire.layout.actions.GetTopReorderedProductsAction
import com.faire.layout.actions.InternalLayoutServiceRpc
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.actions.insights.LayoutV3InsightsAction
import com.faire.layout.actions.logged_out.GetLayoutV3LoggedOutAction
import com.faire.layout.actions.seo.SeoActionModule
import com.faire.layout.actions.trends.AdminFaireForecastAction
import com.faire.layout.actions.trends.AdminTrendsAction
import com.faire.layout.actions.trends.FaireForecastApi
import com.faire.layout.actions.trends.TrendsAction
import com.faire.layout.brand_page.logged_in.brand_page_shipping_details.endpoint.GetLayoutV3BrandPageShippingDetailsAction
import misk.web.WebActionModule

internal object LayoutActionsModule : KAbstractModule() {
    override fun configure() {
        // Client-facing actions
        install(WebActionModule.create<GetLayoutV3BrandPageCategoryNavigationAction>())
        install(WebActionModule.create<GetLayoutV3BrandPageGridAction>())
        install(WebActionModule.create<LayoutBrowseAndCategoryPageAction>())
        install(WebActionModule.create<GetLayoutV3Action>())
        install(WebActionModule.create<GetLayoutV3BrandPageSearchSuggestionsAction>())
        install(WebActionModule.create<GetLayoutV3BrandPageLayoutAction>())
        install(WebActionModule.create<GetLayoutV3ProductPageLayoutAction>())
        install(WebActionModule.create<GetLayoutV3SearchPageAction>())
        install(WebActionModule.create<GetLayoutV3CartAction>())
        install(WebActionModule.create<GetLayoutV3FairePaySetupCompleteAction>())
        install(WebActionModule.create<GetLayoutV3SideCartRecommendationsAction>())
        install(WebActionModule.create<GetProductDetailPageAction>())
        install(WebActionModule.create<GetProductPromoMessagesAction>())
        install(WebActionModule.create<GetTopReorderedProductsAction>())
        install(WebActionModule.create<GetLayoutV3BrandPageBannerAction>())
        install(WebActionModule.create<GetLayoutV3BrandPageHeaderAction>())
        install(WebActionModule.create<GetLayoutV3BrandPageAboutAction>())
        install(WebActionModule.create<GetLayoutV3BrandPageShippingDetailsAction>())
        install(WebActionModule.create<GetLayoutV3SearchSuggestionsEmptyPageAction>())
        install(WebActionModule.create<GetLayoutV3HomepageAction>())
        install(WebActionModule.create<GetLayoutV3BrowseTabAction>())
        install(WebActionModule.create<GetLayoutV3SeeMoreAction>())
        install(WebActionModule.create<GetLayoutV3ThematicIdeaPageAction>())
        install(WebActionModule.create<GetLayoutV3StoresLikeYoursPageAction>())
        install(WebActionModule.create<GetLayoutV3TilesAction>())
        install(WebActionModule.create<GetLayoutV3LoggedOutAction>())
        install(WebActionModule.create<GetLayoutV3TrendsAction>())
        install(WebActionModule.create<GetLayoutV3ReorderHubAction>())
        install(WebActionModule.create<GetLayoutV3OrdersAction>())
        install(WebActionModule.create<GetLayoutV3FaireSourceAtcMiniShopAction>())
        install(WebActionModule.create<GetLayoutV3PostAtcToastAction>())
        install(WebActionModule.create<GetLayoutV3FaireSourceCheckoutInterstitialAction>())
        install(WebActionModule.create<GetLayoutV3FaireSourceShopProductViewAction>())
        install(WebActionModule.create<GetLayoutV3FaireSourceShopBrandViewAction>())
        install(WebActionModule.create<GetLayoutV3FaireSourceShopPageHeaderAction>())
        install(WebActionModule.create<GetLayoutV3FindSimilarAction>())
        install(WebActionModule.create<GetLayoutV3FlashSalesAction>())
        install(WebActionModule.create<GetLayoutV3SearchRecentlyViewedAction>())
        install(WebActionModule.create<GetLayoutV3RecommendationsSectionAction>())
        install(WebActionModule.create<GetLayoutV3RecommendationsLandingPageAction>())
        install(WebActionModule.create<LayoutV3InsightsAction>())
        install(WebActionModule.create<AdminFaireForecastAction>())
        install(WebActionModule.create<AdminTrendsAction>())
        install(WebActionModule.create<GeneratePageLayoutV3Action>())
        install(WebActionModule.create<FaireForecastApi>())
        install(WebActionModule.create<TrendsAction>())
        install(SeoActionModule)

        // Internal-facing RPCs
        install(WebActionModule.create<InternalLayoutServiceRpc>())
        install(WebActionModule.create<BatchFetchRetailerAssistantProductsAndBrandsAction>())
    }
}
