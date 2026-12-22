package com.faire.product.arrangement.test_rule

import com.faire.brand.shop_preferences.ShopPreferencesUpdateFeatureTestModule
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.prepack.DbBackendProductCollection
import com.faire.prepack.ProductCollectionModule
import com.faire.product.api.ProductArrangementFeatureTestModule
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.search.FakeSearchServiceClientModule
import com.faire.search.filters.maker_products.MakerProductsRetrieverModule
import com.faire.test.feature.FeatureTestModule

internal object MarketplaceArrangementIntegrationTestModule : FeatureTestModule(
    entityRoots = setOf(DbBackendProductCollection::class),
    includes = listOf(
        MakerProductsRetrieverModule,
        ProductArrangementFeatureTestModule,
        ProductCollectionModule,
        ProductReadBrandUsersFeatureTestModule,
        ProductReadFeatureTestModule,
        ShopPreferencesUpdateFeatureTestModule,
        FakeSearchServiceClientModule,
        TestCoreWireCacheModule,
    ),
    overrides = listOf(TestStringTranslatorModule),
)
