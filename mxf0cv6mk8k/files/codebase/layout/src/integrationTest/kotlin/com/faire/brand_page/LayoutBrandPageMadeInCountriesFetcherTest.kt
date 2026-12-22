package com.faire.brand_page

import com.faire.address.Country
import com.faire.brand.seams.BrandPageMadeInCountriesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageMadeInCountriesFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: LayoutBrandPageMadeInCountriesFetcher

    @Inject
    private lateinit var seam: BrandPageMadeInCountriesFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `the seam resolves to the Layout implementation`() {
        assertThat(seam).isInstanceOf(LayoutBrandPageMadeInCountriesFetcher::class.java)
    }

    @Test
    fun `returns the countries of two products made in different countries`() {
        val brandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.USA)
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.MEX)

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactlyInAnyOrder(Country.USA, Country.MEX)
    }

    @Test
    fun `collapses products made in the same country`() {
        val brandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.CAN)
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.CAN)
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.CAN)

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.CAN)
    }

    @Test
    fun `excludes products that are not published`() {
        val brandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.USA)
        for (lifecycleState in listOf(
            Product.LifecycleState.DRAFT,
            Product.LifecycleState.UNPUBLISHED,
            Product.LifecycleState.SOFT_DELETED,
        )) {
            testSetupHelper.createProductForBrand(
                brandToken,
                lifecycleState = lifecycleState,
                madeInCountry = Country.CHN,
            )
        }

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.USA)
    }

    @Test
    fun `excludes products that are not for sale`() {
        val brandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.USA)
        testSetupHelper.createProductForBrand(
            brandToken,
            state = Product.State.SALES_PAUSED,
            madeInCountry = Country.CHN,
        )

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.USA)
    }

    @Test
    fun `ignores products without a made in country`() {
        val brandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = null)
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.ITA)

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.ITA)
    }

    @Test
    fun `returns an empty set when every product has no made in country`() {
        val brandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = null)

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).isEmpty()
    }

    @Test
    fun `does not include the products of another brand`() {
        val brandToken = createBrandWithLastProductAddedAt()
        val otherBrandToken = createBrandWithLastProductAddedAt()
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.USA)
        testSetupHelper.createProductForBrand(otherBrandToken, madeInCountry = Country.JPN)

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.USA)
        assertThat(fetcher.getMadeInCountriesForBrand(otherBrandToken)).containsExactly(Country.JPN)
    }

    @Test
    fun `returns an empty set when the brand has no lastProductAddedAt, whatever its products`() {
        val brandToken = createBrandWithLastProductAddedAt(lastProductAddedAt = null)
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.USA)

        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).isEmpty()
    }

    @Test
    fun `returns an empty set for a brand that is not replicated`() {
        assertThat(fetcher.getMadeInCountriesForBrand(Token.generate<BRAND>())).isEmpty()
    }

    @Test
    fun `serves the cached set until lastProductAddedAt changes`() {
        val firstAddedAt = clock.currentDateTime()
        val brandToken = createBrandWithLastProductAddedAt(lastProductAddedAt = firstAddedAt)
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.USA)
        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.USA)

        // Same lastProductAddedAt: the entry for (brand, lastProductAddedAt) is reused, as in the backend.
        testSetupHelper.createProductForBrand(brandToken, madeInCountry = Country.MEX)
        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactly(Country.USA)

        // A newer lastProductAddedAt is a new key, so the set is recomputed and includes the new product.
        testSetupHelper.updateBrand(brandToken) { it.copy(lastProductAddedAt = firstAddedAt.plusMinutes(1)) }
        assertThat(fetcher.getMadeInCountriesForBrand(brandToken)).containsExactlyInAnyOrder(Country.USA, Country.MEX)
    }

    private fun createBrandWithLastProductAddedAt(
        lastProductAddedAt: DateTime? = clock.currentDateTime(),
    ): Token<BRAND> {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.updateBrand(brand.token) { it.copy(lastProductAddedAt = lastProductAddedAt) }
        return brand.token
    }
}
