package com.faire.shop_integration

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shop_integration.faire.brand.admin.ForShopifyImpersonationSurvey
import com.faire.vendor.dx.DxCloudServiceApi
import com.faire.vendor.dx.DxManager
import com.faire.vendor.dx.dxManager
import com.faire.vendor.dx.dxServiceApi
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.Provides
import jakarta.inject.Singleton
import okhttp3.OkHttpClient

internal object ShopifyImpersonationDxModule : KAbstractModule() {
    override fun configure() {}

    @Singleton
    @Provides
    @ForShopifyImpersonationSurvey
    internal fun providesShopifyImpersonationSurveyDxManager(
        gson: Gson,
        secretConfigVars: SecretConfigVars,
        okHttpClientBuilderProvider: Provider<OkHttpClient.Builder>,
        dxCloudServiceApi: DxCloudServiceApi,
        clock: Clock,
    ): DxManager {
        return dxManager(
            dxServiceApi = dxServiceApi(
                gson = gson,
                okHttpClientBuilder = okHttpClientBuilderProvider.get(),
                secretConfigVars = secretConfigVars,
                secretKey = BackendSecretConfigKey.DX_SHOP_IMPERSONATION_FEEDBACK_KEY,
            ),
            dxCloudServiceApi = dxCloudServiceApi,
            clock = clock,
        )
    }
}
