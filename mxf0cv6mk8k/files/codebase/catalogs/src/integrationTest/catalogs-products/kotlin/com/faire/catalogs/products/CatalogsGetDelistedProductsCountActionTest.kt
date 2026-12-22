package com.faire.catalogs.products

import com.faire.api.isForbidden
import com.faire.capabilities.proto.CapabilityEnum.GENERAL_USER
import com.faire.capabilities.proto.CapabilityEnum.GET_BRAND_INFORMATION
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.authentication.FaireAuthModule
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class CatalogsGetDelistedProductsCountActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Test
    fun `admin with get brand information capability can get delisted products count`() {
        val brand = brandBuilderProvider.get().build()
        val adminUser = adminUserTesterFactory.create(capabilities = setOf(GET_BRAND_INFORMATION))

        assertThat(adminUser.getDelistedProductsCount(brand.token.id)).isEqualTo(0)
    }

    @Test
    fun `admin without get brand information capability cannot get delisted products count`() {
        val brand = brandBuilderProvider.get().build()
        val adminUser = adminUserTesterFactory.create(capabilities = setOf(GENERAL_USER))

        assertThatThrownBy {
            adminUser.getDelistedProductsCount(brand.token.id)
        }.isForbidden()
    }
}
