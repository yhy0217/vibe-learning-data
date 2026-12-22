package com.faire.catalogs.localization

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandCatalogLocaleKeyConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `upsert works correctly`() {
        assertThat(brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(brandToken)).isEmpty()

        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, LocaleKey.DANISH, active = true)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, LocaleKey.ENGLISH_GB, active = true)

        assertThat(brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(brandToken))
            .containsExactlyInAnyOrder(LocaleKey.DANISH, LocaleKey.ENGLISH_GB)

        serviceEventFixture.upsertBrandCatalogLocaleKey(brandToken, LocaleKey.ENGLISH_GB, active = false)
        serviceEventFixture.upsertBrandCatalogLocaleKey(Token.generate(), LocaleKey.ENGLISH_GB, active = true)

        assertThat(brandCatalogLocaleKeyProvider.getActiveBrandCatalogLocales(brandToken))
            .containsExactly(LocaleKey.DANISH)
    }
}
