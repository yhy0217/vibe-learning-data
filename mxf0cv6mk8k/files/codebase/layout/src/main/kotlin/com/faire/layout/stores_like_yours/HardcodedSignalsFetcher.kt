@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val HARDCODED_SIGNALS = StoresLikeYoursSignals(
    storeType = "beauty & wellness",
    chips = listOf(
        "High-end beauty store",
        "Minimal aesthetic",
        "Located in New York City",
        "Natural Wellness products",
    ),
)

@Singleton
internal class HardcodedSignalsFetcher @Inject constructor() : StoresLikeYoursSignalsFetcher {
    override fun signals(retailerToken: Token<RETAILER>): StoresLikeYoursModuleResult<StoresLikeYoursSignals> {
        return StoresLikeYoursModuleResult.Available(data = HARDCODED_SIGNALS)
    }
}
