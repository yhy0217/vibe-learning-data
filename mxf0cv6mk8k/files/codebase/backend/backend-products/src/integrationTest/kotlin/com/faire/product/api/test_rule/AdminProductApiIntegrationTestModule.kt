package com.faire.product.api.test_rule

import com.faire.product.api.AdminProductApi
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.test.feature.FeatureTestModule
import com.faire.webserver.JerseyResourceModule

internal object AdminProductApiIntegrationTestModule : FeatureTestModule(
    includes = listOf(
        AdminProductApiResourceModule,
        ProductReadBrandUsersFeatureTestModule,
        ProductReadFeatureTestModule,
    ),
)

internal object AdminProductApiResourceModule : JerseyResourceModule() {
    override fun configure() {
        bindResource<AdminProductApi>()
    }
}
