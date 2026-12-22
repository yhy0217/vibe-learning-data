package com.faire.product.feature

import com.faire.brand.BrandBuilderBuildCoreTestModule
import com.faire.brand.BrandBuilderBuildEntitiesTestModule
import com.faire.brand.BrandBuilderBuildFeatureTestModule
import com.faire.brand.BrandSignUpFeatureTestModule
import com.faire.brand.BrandUserTestersTestModule
import com.faire.brand.NoopCrmServiceClientTestModule
import com.faire.test.feature.FeatureTestModule
import com.faire.test.feature.testers.AdminUserTestersTestModule
import com.faire.users.DbUserReference

object ProductReadBrandUsersFeatureTestModule : FeatureTestModule(
    entityRoots = setOf(DbUserReference::class),
    includes = listOf(
        AdminUserTestersTestModule,
        BrandBuilderBuildEntitiesTestModule,
        BrandBuilderBuildFeatureTestModule,
        BrandSignUpFeatureTestModule,
        BrandUserTestersTestModule,
    ),
)

object ProductReadBrandUsersCoreTestModule : FeatureTestModule(
    entityRoots = ProductReadBrandUsersFeatureTestModule.entityRoots,
    includes = ProductReadBrandUsersFeatureTestModule.includes.flatMap { module ->
        when (module) {
            BrandBuilderBuildFeatureTestModule -> listOf(BrandBuilderBuildCoreTestModule, NoopCrmServiceClientTestModule)
            else -> listOf(module)
        }
    },
)
