package com.faire.prepack

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.RedisOnlyCache
import com.faire.core.cache.serialization.RedisCacheKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.redis.FakeRedisClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class LayoutPrePackUtilsDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var dataLoader: LayoutPrePackUtilsDataLoader

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var redisClient: FakeRedisClient

    @Inject
    private lateinit var cacheRegistry: RedisOnlyCache.Registry

    @Test
    fun `empty batches do not read or invalidate Redis`() {
        val readsBefore = redisClient.mGetCount.get()
        val deletesBefore = redisClient.deleteCount.get()

        val result = dataLoader.getPrepackDataByProductTokens(listOf())
        dataLoader.invalidateCache(listOf())

        assertThat(result).isEmpty()
        assertThat(redisClient.mGetCount.get()).isEqualTo(readsBefore)
        assertThat(redisClient.deleteCount.get()).isEqualTo(deletesBefore)
    }

    @Test
    fun `batch misses load prepacks and cache missing products as empty lists`() {
        val firstProduct = createProductWithPrepack()
        val secondProduct = createProductWithPrepack()
        val missingProduct = Token.generate<PRODUCT>()
        val products = listOf(firstProduct, secondProduct, missingProduct)
        val readsBefore = redisClient.mGetCount.get()

        val result = dataLoader.getPrepackDataByProductTokens(products)

        assertThat(result.map { it.itemProductToken }).containsExactlyInAnyOrder(firstProduct, secondProduct)
        assertThat(redisClient.mGetCount.get() - readsBefore).isEqualTo(1)
        assertThat(products).allSatisfy { product ->
            val key = redisKey(product)
            assertThat(redisClient.getBytes(key).get()).isNotNull()
            assertThat(redisClient.ttl(key).get()).isEqualTo(Duration.ofHours(24).seconds)
        }
    }

    @Test
    fun `each batch reads Redis again and serves hits instead of loading source data`() {
        val product = createProductWithPrepack()
        val missingProduct = Token.generate<PRODUCT>()
        val products = listOf(product, missingProduct)
        assertThat(dataLoader.getPrepackDataByProductTokens(products)).hasSize(1)
        val emptyData = redisClient.getBytes(redisKey(missingProduct)).get()!!
        redisClient.setWithExpiry(
            key = redisKey(product),
            data = emptyData,
            expireMillis = Duration.ofHours(24).toMillis(),
        ).get()
        val readsBefore = redisClient.mGetCount.get()

        val result = dataLoader.getPrepackDataByProductTokens(products)

        assertThat(result).isEmpty()
        assertThat(redisClient.mGetCount.get() - readsBefore).isEqualTo(1)
    }

    @Test
    fun `invalidated entries reload from source and return to Redis`() {
        val product = createProductWithPrepack()
        val products = listOf(product)
        val original = dataLoader.getPrepackDataByProductTokens(products)
        val key = redisKey(product)

        dataLoader.invalidateCache(products)

        assertThat(redisClient.getBytes(key).get()).isNull()
        assertThat(dataLoader.getPrepackDataByProductTokens(products)).isEqualTo(original)
        assertThat(redisClient.getBytes(key).get()).isNotNull()
    }

    private fun createProductWithPrepack(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        val option = testSetupHelper.createProductOption(product.token, brand.token)
        testSetupHelper.createPrepackForProductOptions(
            productEvent = product,
            optionsAndQuantities = listOf(option.token to 1),
        )
        return product.token
    }

    private fun redisKey(product: Token<PRODUCT>): RedisCacheKey<Token<PRODUCT>> {
        val cacheName = cacheRegistry.getByPrefix("LayoutPrePackDataCache_").single().getCacheName()
        return RedisCacheKey(cacheName = cacheName, cacheKey = product, productArea = ProductArea.PREPACKS)
    }
}
