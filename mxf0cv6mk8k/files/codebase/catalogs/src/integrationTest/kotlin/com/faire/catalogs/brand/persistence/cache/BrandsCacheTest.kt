package com.faire.catalogs.brand.persistence.cache

import com.faire.api.NotFoundException
import com.faire.brand.createBrand
import com.faire.brand.updateBrand
import com.faire.brand.updateBrands
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.api.BrandsCache
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_CORE)
internal class BrandsCacheTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var brandsCache: BrandsCache

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `brand cache should throw not found if brand doesn't exist`() {
        assertThatThrownBy {
            brandsCache.getBrand("b_bad_brand_token".toToken())
        }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `brand cache should return brand view`() {
        val brand = serviceEventFixture.createBrand("First brand")
        with(brandsCache.getBrand(brand.token)) {
            assertThat(token).isEqualTo(brand.token)
            assertThat(untranslatedName).isEqualTo("First brand")
        }
    }

    @Test
    fun `brand cache should be invalidated on new events for that brand`() {
        val brand = serviceEventFixture.createBrand("First brand")
        with(brandsCache.getBrand(brand.token)) {
            assertThat(token).isEqualTo(brand.token)
            assertThat(untranslatedName).isEqualTo("First brand")
        }

        serviceEventFixture.updateBrand(brand.token) { it.copy(name = "Updated brand") }
        // The cache should be invalidated after the update event.
        // If it's not invalidated, the test will fail as the cache will return the old value.
        assertThat(brandsCache.getBrand(brand.token).untranslatedName).isEqualTo("Updated brand")
    }

    @Test
    fun `brand cache should be invalidated on batch update`() {
        val manyBrandNames = (1..10).map { index -> "Brand $index" }
        val updatedBrandNames = (1..5).map { index -> "Updated Brand $index" }
        val manyBrandTokens = manyBrandNames.map { serviceEventFixture.createBrand(it).token }

        val manyBrands = brandsCache.getBrandsByTokens(manyBrandTokens)
        assertThat(manyBrands.values.map { it.untranslatedName }).containsExactlyInAnyOrderElementsOf(manyBrandNames)

        serviceEventFixture.updateBrands(
            mapOf(
                manyBrandTokens[0] to { it.copy(name = updatedBrandNames[0]) },
                manyBrandTokens[1] to { it.copy(name = updatedBrandNames[1]) },
                manyBrandTokens[2] to { it.copy(name = updatedBrandNames[2]) },
                manyBrandTokens[3] to { it.copy(name = updatedBrandNames[3]) },
                manyBrandTokens[4] to { it.copy(name = updatedBrandNames[4]) },
            ),
        )

        // The cache should be invalidated after the update event.
        // If it's not invalidated, the test will fail as the cache will return the old value.
        assertThat(brandsCache.getBrand(manyBrandTokens[3]).untranslatedName).isEqualTo("Updated Brand 4")
        // Brands that weren't invalidated should still work as expected
        assertThat(brandsCache.getBrand(manyBrandTokens[7]).untranslatedName).isEqualTo("Brand 8")
    }

    @Test
    fun `brand cache should work with many brands`() {
        val brand = serviceEventFixture.createBrand("First brand")
        assertThat(brandsCache.getBrand(brand.token).untranslatedName).isEqualTo("First brand")

        val manyBrandNames = (1..10).map { index -> "Brand $index" }
        val manyBrandTokens = manyBrandNames.map { serviceEventFixture.createBrand(it).token }

        val manyBrands = brandsCache.getBrandsByTokens(manyBrandTokens)
        assertThat(manyBrands).hasSize(10)
        assertThat(manyBrands.values.map { it.untranslatedName }).containsExactlyInAnyOrderElementsOf(manyBrandNames)

        val halfTheBrands = brandsCache.getBrandsByTokens(manyBrandTokens.take(5))
        assertThat(halfTheBrands.values.map { it.untranslatedName })
            .containsExactlyInAnyOrderElementsOf(manyBrandNames.take(5))

        // The first one should also still be there
        assertThat(brandsCache.getBrand(brand.token).untranslatedName).isEqualTo("First brand")
    }
}
