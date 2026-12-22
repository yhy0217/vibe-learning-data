package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.StoresLikeYoursPageLayoutRequest
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class StoresLikeYoursPageLayoutFetcher @Inject internal constructor(
    private val storesLikeYoursPageLayoutCompiler: StoresLikeYoursPageLayoutCompiler,
) {
    fun getPage(retailerToken: Token<RETAILER>): ViewLayout {
        return storesLikeYoursPageLayoutCompiler.getSDUIPage(
            request = StoresLikeYoursPageLayoutRequest(),
            identifier = retailerToken.id,
        )
    }
}
