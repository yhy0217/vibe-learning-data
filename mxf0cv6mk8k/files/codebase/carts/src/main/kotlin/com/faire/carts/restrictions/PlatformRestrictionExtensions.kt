package com.faire.carts.restrictions

import com.faire.carts.v2.CartRetailer

internal fun CartRetailer.hasBusinessUseBuyerRestriction(): Boolean {
    return isReseller == false
}

internal fun CartRetailer.hasAnyPlatformRestriction(): Boolean {
    return onlineOnly || socialSeller || hasBusinessUseBuyerRestriction()
}
