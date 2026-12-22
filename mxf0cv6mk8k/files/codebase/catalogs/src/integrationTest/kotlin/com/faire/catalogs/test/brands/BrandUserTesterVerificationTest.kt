package com.faire.catalogs.test.brands

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BrandUserTesterVerificationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Test
    fun `verify inSession correctly populates session data`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)

        brandUser.inSession {
            val sessionData = sessionDataProvider.getOrThrow()
            assertThat(sessionData.userTokenString).isEqualTo(brand.ownerUserToken!!.id)
            assertThat(sessionData.brandTokenString).isEqualTo(brand.token.id)
        }
    }
}
