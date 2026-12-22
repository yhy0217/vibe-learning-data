package com.faire.product_catalogs.test_rule

import com.faire.test.feature.FeatureTestModule

internal object ProductCatalogConversionTestModule : FeatureTestModule(
    includes = listOf(ProductCatalogIntegrationTestModule),
    overrides = listOf(ProductCatalogAdaptorTestModule),
)
