package com.faire.search.value_prop_banner

import com.faire.proto.data.Component

internal interface ProgramSearchBannerProvider {
    fun matchesQuery(query: String): Boolean

    fun shouldShow(context: SearchValuePropBannerContext): Boolean

    fun buildBanner(context: SearchValuePropBannerContext): List<Component>
}
