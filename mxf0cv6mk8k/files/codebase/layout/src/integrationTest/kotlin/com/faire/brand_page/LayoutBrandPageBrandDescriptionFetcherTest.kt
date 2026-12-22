package com.faire.brand_page

import com.faire.api.isNotFound
import com.faire.brand.seams.BrandPageBrandDescriptionFetcher
import com.faire.brand.updateBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val ENGLISH_DESCRIPTION = "An English description"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageBrandDescriptionFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutBrandPageBrandDescriptionFetcher

    @Inject
    private lateinit var seam: BrandPageBrandDescriptionFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `the Layout injector binds the seam to the Layout implementation`() {
        assertThat(seam).isInstanceOf(LayoutBrandPageBrandDescriptionFetcher::class.java)
    }

    @Test
    fun `returns the raw description with no translation metadata`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.serviceEventFixture.updateBrand(brand.token) { it.copy(description = ENGLISH_DESCRIPTION) }

        val retailerUser = retailerUserTesterFactory.create()

        val result = retailerUser.inSession {
            fetcher.getUserTranslatedDescription(brand.token, LocaleKey.FRENCH)
        }

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(translated).isEqualTo(ENGLISH_DESCRIPTION)
            assertThat(originalLocaleId).isNull()
            assertThat(original).isNull()
        }
    }

    @Test
    fun `returns null for a brand with a null description`() {
        val brand = testSetupHelper.createBrand()

        val retailerUser = retailerUserTesterFactory.create()

        val result = retailerUser.inSession {
            fetcher.getUserTranslatedDescription(brand.token, LocaleKey.ENGLISH)
        }

        assertThat(result).isNull()
    }

    @Test
    fun `throws notFound for an unknown brand token`() {
        val retailerUser = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUser.inSession {
                fetcher.getUserTranslatedDescription(Token.generate<BRAND>(), LocaleKey.ENGLISH)
            }
        }.isNotFound()
    }
}
