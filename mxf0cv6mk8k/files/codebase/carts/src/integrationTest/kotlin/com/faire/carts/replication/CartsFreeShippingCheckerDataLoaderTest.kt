package com.faire.carts.replication

import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.free_shipping.FreeShippingChecker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsFreeShippingCheckerDataLoaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var freeShippingCheckerDataLoader: FreeShippingChecker.DataLoader

    @Test
    fun `shipsFromCountry is populated from brand inferredShipsFrom`() {
        val userToken = Token.generate<USER>()
        val brandToken = Token.generate<BRAND>()

        testSetupHelper.createBrand(
            token = brandToken,
            ownerUserToken = userToken,
            shipsFromCountry = Country.USA,
            inferredShipsFromCountry = Country.AUS,
        )

        val shipsFromCountry = freeShippingCheckerDataLoader.getBrands(listOf(brandToken)).single().shipsFromCountry()
        assertThat(shipsFromCountry).isEqualTo(Country.AUS)
    }
}
