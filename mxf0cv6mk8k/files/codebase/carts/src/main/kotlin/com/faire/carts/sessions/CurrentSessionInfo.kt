package com.faire.carts.sessions

import com.faire.carts.v2.CartRetailer

internal sealed interface CurrentSessionInfo

internal data class RetailerSessionInfo(
    val retailer: CartRetailer,
) : CurrentSessionInfo {
    companion object
}
