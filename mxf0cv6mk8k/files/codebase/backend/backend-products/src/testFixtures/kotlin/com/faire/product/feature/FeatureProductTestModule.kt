package com.faire.product.feature

import com.faire.brand.BrandBuilderEntitiesTestModule
import com.faire.brand.BrandBuilderFeatureTestModule
import com.faire.product.ProductBuilderEntitiesTestModule
import com.faire.product.ProductBuilderFeatureTestModule
import com.faire.test.feature.FeatureTestModule

object FeatureProductTestModule : FeatureTestModule(
    includes = listOf(
        BrandBuilderFeatureTestModule,
        BrandBuilderEntitiesTestModule,
        ProductBuilderFeatureTestModule,
        ProductBuilderEntitiesTestModule,
    ),
)
