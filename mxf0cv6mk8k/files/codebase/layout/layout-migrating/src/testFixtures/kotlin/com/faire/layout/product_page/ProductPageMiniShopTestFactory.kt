package com.faire.layout.product_page

import com.faire.events.ImpressionsRecorder
import com.faire.search.SearchRecommendedProductsClient
import com.faire.settings.Settings

fun testMiniShopGridTarget(settings: Settings): MiniShopGridTarget = MiniShopGridTarget(settings = settings)

fun testMoreFromBrandGridProductsFetcher(
    productPageLayoutHelper: ProductPageMiniShopLayoutHelper,
    searchRecommendedProductsClient: SearchRecommendedProductsClient,
    impressionsRecorder: ImpressionsRecorder,
    settings: Settings,
): MoreFromBrandGridProductsFetcher = MoreFromBrandGridProductsFetcher(
    productPageLayoutHelper = productPageLayoutHelper,
    searchRecommendedProductsClient = searchRecommendedProductsClient,
    impressionsRecorder = impressionsRecorder,
    settings = settings,
)
