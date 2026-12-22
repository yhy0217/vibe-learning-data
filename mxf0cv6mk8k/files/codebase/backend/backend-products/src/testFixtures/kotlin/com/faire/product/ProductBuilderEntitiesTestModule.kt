package com.faire.product

import com.faire.taxonomy.DbTaxonomyType
import com.faire.test.feature.FeatureTestModule

object ProductBuilderEntitiesTestModule : FeatureTestModule(
    entityRoots = setOf(
        DbBackendProduct::class,
        DbBackendProductOption::class,
        DbBackendProductVariationMap::class,
        DbTaxonomyType::class,
    ),
)
