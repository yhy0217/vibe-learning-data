package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `getMadeIn returns the brand made-in country`() {
        val brand = testSetupHelper.createBrand(madeInCountry = Country.FRA)

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandQueries.getMadeIn(session, brand.token)).isEqualTo(Country.FRA)
        }
    }

    @Test
    fun `getMadeIn returns null when the brand has no made-in country`() {
        val brand = testSetupHelper.createBrand(madeInCountry = null)

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandQueries.getMadeIn(session, brand.token)).isNull()
        }
    }

    @Test
    fun `getMadeIn returns null for an unknown brand`() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandQueries.getMadeIn(session, Token.generate<BRAND>())).isNull()
        }
    }
}
