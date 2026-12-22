package com.faire.product.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.webserver.JerseyResourceModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.ws.rs.Path

object ProductReviewsFeatureTestModule : KAbstractModule() {
    override fun configure() {
        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<FeatureTestProductReviewsApi>()
            }
        })
    }
}

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@Path("/api/product")
internal class FeatureTestProductReviewsApi @Inject constructor(
    real: RealProductReviewsApi,
) : ProductReviewsApi by real
