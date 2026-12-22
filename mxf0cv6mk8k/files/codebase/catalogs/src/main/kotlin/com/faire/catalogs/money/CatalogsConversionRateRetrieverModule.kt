package com.faire.catalogs.money

import com.faire.catalogs.money.service.CatalogsConversionRateRetrieverDataLoader
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.money.CachedConversionRateRetriever
import com.faire.money.CachedConversionRateRetrieverModule
import com.faire.money.ConversionRateLoader
import com.faire.money.ConversionRateLoader.ConversionRateRetrieverDataLoader
import com.faire.money.ConversionRateRetriever
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.math.BigDecimal
import java.time.Duration

// Number of distinct currency pairs
private const val CURRENCY_PAIR_COUNT = 90L

object CatalogsConversionRateRetrieverModule : KAbstractModule() {
    override fun configure() {
        install(CachedConversionRateRetrieverModule)
        bind<ConversionRateRetrieverDataLoader>().to<CatalogsConversionRateRetrieverDataLoader>()

        ConversionRateRetriever.Companion.registerCurrencyOverrides()
    }

    @Provides
    @Singleton
    internal fun provideCachedConversionRateRetriever(
        factory: CachedConversionRateRetriever.Factory,
        caffeineProvider: CaffeineProvider,
        conversionRateLoader: ConversionRateLoader,
    ): CachedConversionRateRetriever {
        val cache = caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofHours(12),
            cacheName = "CatalogsConversionRateRetriever.rates",
            valueTypeLiteral = object : TypeLiteral<BigDecimal>() {},
            batchLoadFunction = { keys: Set<Pair<CurrencyUnit, CurrencyUnit>> ->
                conversionRateLoader.batchLoad(keys)
            },
            maximumSize = CURRENCY_PAIR_COUNT,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.CURRENCY_CONVERSION,
        )
        return factory.create(cache)
    }
}
