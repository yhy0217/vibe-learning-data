@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment

internal object StoresLikeYoursHubProductCarouselDataResolver {
    fun resolve(products: StoresLikeYoursHubProductList?, componentName: String): StoresLikeYoursHubProductCarouselData? {
        if (products == null) return null
        return StoresLikeYoursHubProductCarouselData(
            recoveryKeys = products.products.map { ProductForEnrichment(token = it) },
            onClickEventName = componentName,
            storeType = products.storeType,
        )
    }
}
