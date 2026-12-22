package com.faire.catalogs.product_listing_quality.service.criteria_config

import com.faire.core.gson.adapters.DateTimeTypeAdapter
import com.faire.core.misk.inject.KAbstractModule
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.joda.time.DateTime

internal object ListingQualityCriteriaConfigModule : KAbstractModule() {
    override fun configure() {
    }

    @Singleton
    @Provides
    @ForListingQualityCriteriaConfig
    internal fun providesGsonForListingQualityCriteriaConfig(): Gson {
        return GsonBuilder()
            .registerTypeAdapter(DateTime::class.java, DateTimeTypeAdapter())
            .create()
    }
}
