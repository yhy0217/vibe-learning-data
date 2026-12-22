package com.faire.product.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.BackendProductOptionPriceProviderModule
import com.faire.product.ProductArrangementModule
import com.faire.webserver.JerseyResourceModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Path

object ProductArrangementFeatureTestModule : KAbstractModule() {
    override fun configure() {
        install(BackendProductOptionPriceProviderModule)
        install(ProductArrangementModule)
        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<FeatureTestMarketplaceArrangementApi>()
                bindResource<FeatureTestRearrangeProductsApi>()
            }
        })
    }
}

@Singleton
@Path("/api/brand/products")
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FeatureTestMarketplaceArrangementApi @Inject constructor(
    real: RealMarketplaceArrangementApi,
) : MarketplaceArrangementApi by real

@Singleton
@Path("/api/product")
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FeatureTestRearrangeProductsApi @Inject constructor(
    real: RealRearrangeProductsApi,
) : RearrangeProductsApi by real
