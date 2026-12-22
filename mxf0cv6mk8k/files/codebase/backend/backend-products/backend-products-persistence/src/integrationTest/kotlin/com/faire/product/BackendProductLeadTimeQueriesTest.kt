package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductCustomizationTypeEnum
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductLeadTimeQueriesTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `findProductTokensWithActiveCustomizations returns empty set for empty input`() {
        transactor.callPrimaryReadOnly { session ->
            val result = BackendProductLeadTimeQueries.findProductTokensWithActiveCustomizations(
                session = session,
                productTokens = listOf(),
            )
            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `findProductTokensWithActiveCustomizations returns products with active customizations`() {
        val productWithActiveCustomization = createProductToken()
        val productWithoutCustomizations = createProductToken()
        val productWithInactiveCustomization = createProductToken()

        createCustomization(
            productToken = productWithActiveCustomization,
            active = true,
        )
        createCustomization(
            productToken = productWithInactiveCustomization,
            active = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val result = BackendProductLeadTimeQueries.findProductTokensWithActiveCustomizations(
                session = session,
                productTokens = listOf(
                    productWithActiveCustomization,
                    productWithoutCustomizations,
                    productWithInactiveCustomization,
                ),
            )
            assertThat(result).containsExactly(productWithActiveCustomization)
        }
    }

    @Test
    fun `findProductTokensWithActiveCustomizations returns empty for products without active customizations`() {
        val productWithoutCustomizations = createProductToken()
        val productWithInactiveCustomization = createProductToken()

        createCustomization(
            productToken = productWithInactiveCustomization,
            active = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val result = BackendProductLeadTimeQueries.findProductTokensWithActiveCustomizations(
                session = session,
                productTokens = listOf(
                    productWithoutCustomizations,
                    productWithInactiveCustomization,
                ),
            )
            assertThat(result).isEmpty()
        }
    }

    private fun createProductToken(): Token<PRODUCT> {
        return serviceEventFixture.createProduct(brand.token!!.toToken<BRAND>()).token
    }

    private fun createCustomization(
        productToken: Token<PRODUCT>,
        active: Boolean,
    ) {
        serviceEventFixture.createProductCustomization(
            token = Token.generate<PRODUCT_CUSTOMIZATION>(),
            productToken = productToken,
            brandToken = brand.token!!.toToken(),
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = "Customization",
            retailerInputMaxChars = 100L,
            active = active,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
        )
    }
}
