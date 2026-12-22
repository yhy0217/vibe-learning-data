package com.faire.catalogs.inventory.actions

import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.endpoint.AdminClearBrandProductInventoryAction
import com.faire.catalogs.inventory.persistence.queries.ProductOptionInventoryUnitQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.isUntracked
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class AdminClearBrandProductInventoryActionIntegrationTest {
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

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUser = brandUserTesterFactory.signUp(brand)
        adminUser = adminUserTesterFactory.create(
            capabilities = setOf(CapabilityEnum.ADMIN_MANAGE_PRODUCT_INVENTORY),
        )
    }

    @Test
    fun `admin clear inventory sets brand's options to untracked`() {
        val products = (0 until 2).map { idx ->
            productBuilderProvider.get()
                .setName("product $idx")
                .build(brand)
        }

        // Set all the inventory levels to not untracked
        for (product in products) {
            brandUser.updateOnHandInventories(product.options.associate { it.token!! to 10L })
        }

        adminUser.clearBrandProductInventory(brand.token)

        transactor.callPrimaryReadOnly { session ->
            assertThat(products).allSatisfy { product ->
                assertThat(product.options.map { it.token!! }).allSatisfy { productOptionToken ->
                    val onHandInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
                        .replicatedOnHandUnits
                    assertThat(onHandInventory).isUntracked()
                }
            }
        }
    }

    @Test
    fun `admin clear inventory is forbidden without required capability`() {
        adminUser.withCapabilityRemoved(CapabilityEnum.ADMIN_MANAGE_PRODUCT_INVENTORY) {
            assertThatThrownBy {
                adminUser.clearBrandProductInventory(brand.token)
            }.hasMessageContaining("Missing capabilities")
        }
    }
}

private fun AdminUserTester.clearBrandProductInventory(brandToken: Token<BRAND>) {
    action<AdminClearBrandProductInventoryAction>().clearBrandProductInventory(brandToken)
}
