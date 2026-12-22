package com.faire.product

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
import com.faire.product.DbBackendProductOption.Companion.getProductOptions
import com.faire.proto.data.ProductOption
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AnonymousUserTester
import com.faire.users.UserScopedInstanceFactory
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules", modules = [TestCoreWireCacheModule::class])
internal class ProductsWireCacheTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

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
    private lateinit var wireCacheFactory: UserScopedInstanceFactory<WireCache>

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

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

    @Before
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

        val wireCache = wireCacheFactory.create(anonymousUserTesterFactory.create())

        fun getFromDynamo(): ProductOption? = dynamoOperations.getFromDynamo(
            cacheName = DbBackendProductOption.WIRE_CACHE_NAME,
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

        wireCacheTestUtils.deleteDynamoItem(DbBackendProductOption.WIRE_CACHE_NAME, productOption.token!!, LocaleKey.RAW)

        assertThat(wireCache.getProductOptions(listOf(productOption.token!!)).values)
            .singleElement()
            .isEqualTo(productOption)
    }

    private fun setWriteCacheLevels(vararg cacheLevel: CacheLevel) {
        settingsMutator.writeSingleValue(
            setting = WIRE_CACHE_WRITE_LEVEL_220929,
            value = mapOf(
                DbBackendProductOption.WIRE_CACHE_NAME to cacheLevel.toSet(),
            ),
        )
        wireCacheLevelOverrideTracker.clearOverrides()
    }

    private fun setReadCacheLevels(vararg cacheLevel: CacheLevel) {
        settingsMutator.writeSingleValue(
            setting = WIRE_CACHE_READ_LEVEL_220929,
            value = mapOf(
                DbBackendProductOption.WIRE_CACHE_NAME to cacheLevel.toSet() + CacheLevel.Rds,
            ),
        )
        wireCacheLevelOverrideTracker.clearOverrides()
    }
}

private const val WIRE_CACHE_DURATION_SAMPLE_RATE = "80"
