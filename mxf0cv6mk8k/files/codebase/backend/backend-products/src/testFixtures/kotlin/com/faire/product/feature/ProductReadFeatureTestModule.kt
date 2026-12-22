package com.faire.product.feature

import com.faire.brand.ActiveApparelBrandTokensCacheModule
import com.faire.brand.shop_preferences.ShopPreferencesServiceModule
import com.faire.category.feature_test.CategoryFeatureTestModule
import com.faire.core.localization.SharedTestActionScopedCurrencyLocaleKeyModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.money.TestMoneyChangerModule
import com.faire.preorder.PreorderableProductUtilsModule
import com.faire.prepack.PrePackUtilsDataLoaderModule
import com.faire.product.EnhancedProductFetcherDataLoaderModule
import com.faire.product.ProductInformationEnhancerModule
import com.faire.product.ProductTaxProfileReaderModule
import com.faire.product.translation.BackendProductUserTranslationFetcherModule
import com.faire.products.inventory.BackendInventoryRouterModule
import com.faire.products.inventory.OrderingProductInventoryCacheTtlModule
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcherModule
import com.faire.recommendations.ApparelPreorderableProductUtilsModule
import com.faire.retailers.RetailerUserTesterEntitiesTestModule
import com.faire.retailers.RetailerUserTesterFeatureTestModule
import com.faire.settings.CoreAudienceProfileDataAccessor
import com.faire.settings.audience.AudienceProfileDataAccessor
import com.faire.settings.audience.AudienceProfileLookupCacheModule
import com.faire.test.feature.FeatureTestModule
import com.faire.test.feature.testers.UserTestersTestModule
import com.faire.vendor.FakeCurrencyDataModule

object ProductReadFeatureTestModule : FeatureTestModule(
    includes = listOf(
        ActiveApparelBrandTokensCacheModule,
        ApparelPreorderableProductUtilsModule,
        AudienceProfileLookupCacheModule,
        BackendInventoryRouterModule,
        BackendProductUserTranslationFetcherModule,
        CategoryFeatureTestModule,
        EnhancedProductFetcherDataLoaderModule,
        FeatureProductTestModule,
        OrderingProductInventoryCacheTtlModule,
        PrePackUtilsDataLoaderModule,
        PreorderableProductUtilsModule,
        ProductInformationEnhancerModule,
        ProductOptionAvailableInventoryFetcherModule,
        ProductReadAudienceProfileDataAccessorModule,
        ProductReadFakeCurrencyDataModule,
        ProductTaxProfileReaderModule,
        RetailerUserTesterEntitiesTestModule,
        RetailerUserTesterFeatureTestModule,
        SharedTestActionScopedCurrencyLocaleKeyModule,
        ShopPreferencesServiceModule,
        TestMoneyChangerModule,
        UserTestersTestModule,
    ),
)

internal object ProductReadAudienceProfileDataAccessorModule : KAbstractModule() {
    override fun configure() {
        bind<AudienceProfileDataAccessor>().to<CoreAudienceProfileDataAccessor>()
    }
}

internal object ProductReadFakeCurrencyDataModule : KAbstractModule() {
    override fun configure() {
        install(FakeCurrencyDataModule(useRealConversionRateRetriever = false))
    }
}
