package com.faire.layout_compiler.product_tiles.producers

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestSessionDataProvider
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

@TagProductArea(ProductArea.PRODUCT_TILE)
@MiskTest(startService = true)
internal class CatalogPromoCollectionsProducerTest {
    @MiskTestModule
    val module: Module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var catalogPromoCollectionsProducer: CatalogPromoCollectionsProducer

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Test
    fun `CatalogPromoCollectionsProducer fetches CatalogPromoCollections correctly`() {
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
            val catalogPromoCollections = catalogPromoCollectionsProducer.produces(
                brandTokens = setOf(freeShippingBrand.token),
                sessionData = sessionDataProvider.get()!!,
            )
            assertThat(catalogPromoCollections.keys).containsExactly(freeShippingBrand.token)
            assertThat(catalogPromoCollections.values.single().single().token).isEqualTo(brandPromo.token.id)
        }
    }
}
