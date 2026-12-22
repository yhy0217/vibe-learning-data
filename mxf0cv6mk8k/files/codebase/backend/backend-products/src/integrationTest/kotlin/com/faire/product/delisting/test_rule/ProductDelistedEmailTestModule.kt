package com.faire.product.delisting.test_rule

import com.faire.brand.BrandFinderModule
import com.faire.brand.BrandGetFeatureTestModule
import com.faire.brand.shop_preferences.ShopPreferencesServiceModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.crm.BrandRelationshipSourceOfTruthCheckerModule
import com.faire.dates.BusinessDaysDataLoaderModule
import com.faire.orders.CoreShippingTimeEstimatorModule
import com.faire.product.feature.ProductDelistingFeatureTestModule
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.retailers.RetailerSignupFeatureTestModule
import com.faire.test.feature.FeatureTestModule

object ProductDelistedEmailTestModule : FeatureTestModule(
    includes = listOf(
        RetailerSignupFeatureTestModule,
        ProductDelistingFeatureTestModule,
        ProductReadBrandUsersFeatureTestModule,
        ProductReadFeatureTestModule,
        BrandFinderModule,
        BrandGetFeatureTestModule,
        BrandRelationshipSourceOfTruthCheckerModule,
        BusinessDaysDataLoaderModule,
        CoreShippingTimeEstimatorModule,
        ShopPreferencesServiceModule,
    ),
    overrides = listOf(TestStringTranslatorModule),
)
