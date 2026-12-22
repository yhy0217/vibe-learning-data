package com.faire.shop_integration.faire

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.crm.proto.CrmServiceClient
import com.faire.crm.proto.GrpcCrmServiceClient
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object BrandWidgetClientModule : KAbstractModule() {
    override fun configure() {
        bind<BrandWidgetClient>().to<RealBrandWidgetClient>()
    }

    @Singleton
    @Provides
    internal fun providesCrmServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): CrmServiceClient {
        val crmBaseUrl = configVars.getString(BackendConfigKey.CRM_BASE_URL)
        return GrpcCrmServiceClient(s2sGrpcClientFactory.create(crmBaseUrl))
    }
}
