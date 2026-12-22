package com.faire.category.navigation

import com.faire.address.Country
import com.faire.category.navigation.metrics.NavigationTreeServiceExecutionTimeMetric
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.country
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutNavigationTreeService @Inject constructor(
    private val wireCache: WireCache,
) : NavigationTreeService() {
    override val metricServiceName = NavigationTreeServiceExecutionTimeMetric.ServiceName.LAYOUT

    override fun getRetailerDefaultCountry(retailerToken: Token<RETAILER>?): Country? {
        return retailerToken?.let { wireCache.getRetailer(it)?.country() }
    }
}
