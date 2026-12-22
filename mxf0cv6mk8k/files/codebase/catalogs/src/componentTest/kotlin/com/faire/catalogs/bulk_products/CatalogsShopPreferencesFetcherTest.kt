package com.faire.catalogs.bulk_products

import com.faire.brand.createShopPreferences
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.CatalogsShopPreferencesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object CatalogsShopPreferencesFetcherTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CatalogsShopPreferencesFetcherTest {
    @MiskTestModule
    private val module = CatalogsShopPreferencesFetcherTestModule

    @Inject
    private lateinit var fetcher: CatalogsShopPreferencesFetcher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `reads the replicated custom product sort and image tags of each brand`() {
        val customSortBrandToken = Token.generate<BRAND>()
        val defaultSortBrandToken = Token.generate<BRAND>()
        serviceEventFixture.createShopPreferences(
            brandToken = customSortBrandToken,
            productImageTags = "lifestyle",
            useCustomProductSort = true,
        )
        serviceEventFixture.createShopPreferences(brandToken = defaultSortBrandToken, useCustomProductSort = false)

        val shopPreferences = fetcher.get(listOf(customSortBrandToken, defaultSortBrandToken))

        assertThat(shopPreferences.keys).containsExactlyInAnyOrder(customSortBrandToken, defaultSortBrandToken)
        with(shopPreferences.getValue(customSortBrandToken)) {
            assertThat(brandToken).isEqualTo(customSortBrandToken.id)
            assertThat(useCustomProductSort).isTrue()
            assertThat(productImageTags).isEqualTo("lifestyle")
        }
        assertThat(shopPreferences.getValue(defaultSortBrandToken).useCustomProductSort).isFalse()
    }

    @Test
    fun `leaves out brands without replicated shop preferences`() {
        val brandToken = Token.generate<BRAND>()
        val brandWithoutShopPreferences = Token.generate<BRAND>()
        serviceEventFixture.createShopPreferences(brandToken = brandToken)

        assertThat(fetcher.get(listOf(brandToken, brandWithoutShopPreferences)).keys).containsExactly(brandToken)
    }
}
