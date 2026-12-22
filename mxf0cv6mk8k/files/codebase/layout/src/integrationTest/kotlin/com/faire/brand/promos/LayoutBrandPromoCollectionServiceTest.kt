package com.faire.brand.promos

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = true)
internal class LayoutBrandPromoCollectionServiceTest {
    @MiskTestModule
    val module: Module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandPromoCollectionService: LayoutBrandPromoCollectionService

    @Test
    fun `is able to get catalog promo collections from catalogPromoCollectionsCache`() {
        val freeShippingBrand = testSetupHelper.createBrand(
            basedInCountry = Country.USA,
            shipsFromCountry = Country.USA,
        )

        val brandPromo = testSetupHelper.createBrandPromoCollection(
            brandToken = freeShippingBrand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 16_00L,
                    discountCents = 100_00L,
                    minimumAmount = moneyOf(400_00L, CurrencyUnit.USD),
                    discountAmounts = listOf(moneyOf(100_00L, CurrencyUnit.USD)),
                    freeShipping = true,
                ),
            ),
        )

        val retailerUserTester = retailerUserTesterFactory.create()
        retailerUserTester.inSession {
            assertThat(
                brandPromoCollectionService.getCatalogPromoCollectionsFromCache(
                    retailerToken = retailerUserTester.token,
                    brandTokens = listOf(freeShippingBrand.token),
                ).getValue(freeShippingBrand.token).first().token,
            ).isEqualTo(brandPromo.token.id)
        }
    }
}
