package com.faire.product.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.BackendProductOptionPriceProviderModule
import com.faire.webserver.JerseyResourceModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Path

object ProductContextPanelFeatureTestModule : KAbstractModule() {
    override fun configure() {
        install(BackendProductOptionPriceProviderModule)
        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<FeatureTestProductContextPanelApi>()
            }
        })
    }
}

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@Path("/api/product")
internal class FeatureTestProductContextPanelApi @Inject constructor(
    real: RealProductContextPanelApi,
) : ProductContextPanelApi by real
