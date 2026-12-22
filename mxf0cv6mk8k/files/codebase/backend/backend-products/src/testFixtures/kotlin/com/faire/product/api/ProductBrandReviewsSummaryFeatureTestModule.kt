package com.faire.product.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.webserver.JerseyResourceModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Path

object ProductBrandReviewsSummaryFeatureTestModule : KAbstractModule() {
    override fun configure() {
        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<FeatureTestProductBrandReviewsSummaryApi>()
            }
        })
    }
}

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@Path("/api/product")
internal class FeatureTestProductBrandReviewsSummaryApi @Inject constructor(
    real: RealProductBrandReviewsSummaryApi,
) : ProductBrandReviewsSummaryApi by real
