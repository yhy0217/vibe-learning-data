package com.faire.test.shop_integration

import com.faire.brands.onboarding.FakeBrandsOnboardingServiceClient
import com.faire.brands.proto.BrandsRPCServiceOnboardingMigratingApisServiceClient
import com.faire.core.http.ForS2sRpcClient
import com.faire.core.misk.inject.KAbstractModule

internal object TestBrandsServiceClientDependenciesModule : KAbstractModule() {
    override fun configure() {
        bind<FakeBrandsOnboardingServiceClient>().asEagerSingleton()
        bind<BrandsRPCServiceOnboardingMigratingApisServiceClient>()
            .annotatedWith<ForS2sRpcClient>()
            .to<FakeBrandsOnboardingServiceClient>()
    }
}
