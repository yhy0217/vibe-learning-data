package com.faire.search.value_prop_banner

import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchValuePropBannerHandler @Inject internal constructor(
    private val providers: List<ProgramSearchBannerProvider>,
) {
    fun maybeBuildBanner(context: SearchValuePropBannerContext): List<Component> {
        for (provider in providers) {
            if (provider.matchesQuery(context.query) && provider.shouldShow(context)) {
                return provider.buildBanner(context)
            }
        }
        return listOf()
    }
}
