package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOption.Companion.getProductOptionsByTokens
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.cache.CoreWireCacheTestUtils
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCache.Companion.CacheLevel
import com.faire.core.cache.WireCache.InMemoryCacheKey
import com.faire.core.cache.WireCacheDynamoOperations
import com.faire.core.cache.WireCacheLevelOverrideTracker
import com.faire.core.cache.WireCacheSetting.WIRE_CACHE_READ_LEVEL_220929
import com.faire.core.cache.WireCacheSetting.WIRE_CACHE_WRITE_LEVEL_220929
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val WIRE_CACHE_DURATION_SAMPLE_RATE = "80"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class ProductsWireCacheTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        TestCoreWireCacheModule,
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var dynamoOperations: WireCacheDynamoOperations

    @Inject
    private lateinit var wireCacheTestUtils: CoreWireCacheTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    lateinit var env: Env

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var wireCacheLevelOverrideTracker: WireCacheLevelOverrideTracker

    @BeforeEach
    fun setup() {
        configVars.overrideConfigValue(
            BackendConfigKey.WIRE_CACHE_DURATION_SAMPLE_RATE,
            WIRE_CACHE_DURATION_SAMPLE_RATE,
        )
        for (dynamoTable in wireCacheTestUtils.getDynamoTables()) {
            dynamoDBTableFactory.recreateTable(
                dynamoTable.getEnvSpecificTableName(env),
                DynamoDBKeySchema(dynamoTable.partitionKey, dynamoTable.sortKey),
            )
        }
    }

    @Test
    fun `product_option adjusting READ and WRITE level settings starts and stops dynamo writes`() {
        setWriteCacheLevels()
        setReadCacheLevels()

        val brand = brandBuilderProvider.get().build()

        val product = productBuilderProvider.get().setName("p1").build(brand)
        val productOption = product.options.first()

        fun getFromDynamo(): ProductOption? = dynamoOperations.getFromDynamo(
            cacheName = DbCatalogProductOption.WIRE_CACHE_NAME,
            inMemoryCacheKey = InMemoryCacheKey(productOption.token!!, LocaleKey.RAW),
            protoAdapter = ProductOption.ADAPTER,
        )?.message

        // building the products cached them
        assertThat(getFromDynamo()).isNull()

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption = ProductOptionQueries.findByToken(session, productOption.token!!)
            wireAdapter.toWire(dbProductOption)
        }

        // still isn't populated
        assertThat(getFromDynamo()).isNull()

        // add dynamo
        setWriteCacheLevels(CacheLevel.Dynamo)

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption = ProductOptionQueries.findByToken(session, productOption.token!!)
            wireAdapter.toWire(dbProductOption)
        }

        assertThat(getFromDynamo()).isEqualTo(productOption)

        val productOptionsInCache = wireCache.getProductOptionsByTokens(
            LocaleKey.ENGLISH,
            listOf(productOption.token!!.toToken()),
        ).values

        assertThat(productOptionsInCache)
            .singleElement()
            .isEqualTo(productOption)
    }

    private fun setWriteCacheLevels(vararg cacheLevel: CacheLevel) {
        settingsMutator.writeSingleValue(
            setting = WIRE_CACHE_WRITE_LEVEL_220929,
            value = mapOf(
                DbCatalogProductOption.WIRE_CACHE_NAME to cacheLevel.toSet(),
            ),
        )
        wireCacheLevelOverrideTracker.clearOverrides()
    }

    private fun setReadCacheLevels(vararg cacheLevel: CacheLevel) {
        settingsMutator.writeSingleValue(
            setting = WIRE_CACHE_READ_LEVEL_220929,
            value = mapOf(
                DbCatalogProductOption.WIRE_CACHE_NAME to cacheLevel.toSet() + CacheLevel.Rds,
            ),
        )
        wireCacheLevelOverrideTracker.clearOverrides()
    }
}
