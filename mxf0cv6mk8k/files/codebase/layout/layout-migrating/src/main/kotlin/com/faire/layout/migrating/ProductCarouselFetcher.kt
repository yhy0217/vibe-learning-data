package com.faire.layout.migrating

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutRetailer

interface ProductCarouselFetcher {
    /**
     * Execute a Catnav search
     **/
    fun catnavSearchProductTokens(pathIdentifier: String, filterKeys: List<String>, retailerToken: String? = null):
        List<Token<PRODUCT>>

    fun filterEligibleProductForRetailer(retailer: LayoutRetailer?, products: List<LayoutProduct>): List<LayoutProduct>
}
