package com.faire.search.value_prop_banner

import com.faire.core.session.RetailerSessionData

internal data class SearchValuePropBannerContext(
    val retailerSessionData: RetailerSessionData,
    val query: String,
    val requestId: String?,
    val isMobileApp: Boolean,
)
