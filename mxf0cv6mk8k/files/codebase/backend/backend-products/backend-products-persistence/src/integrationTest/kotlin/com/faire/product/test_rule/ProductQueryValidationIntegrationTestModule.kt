package com.faire.product.test_rule

import com.faire.category.feature_test.CategoryFeatureTestModule
import com.faire.persistence.TestDatabaseModuleFactory.DatabaseType
import com.faire.product.SelectAnyTableRegexQueryInterceptorModule
import com.faire.product.feature.FeatureProductTestModule
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.test.feature.FeatureTestModule

internal object ProductQueryValidationIntegrationTestModule : FeatureTestModule(
    includes = listOf(
        CategoryFeatureTestModule,
        FeatureProductTestModule,
        ProductReadBrandUsersFeatureTestModule,
    ),
    overrides = listOf(SelectAnyTableRegexQueryInterceptorModule),
    relationalDatabase = DatabaseType.MYSQL,
)
