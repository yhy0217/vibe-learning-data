package com.faire.catalogs.products.admin

import com.faire.api.isNotFound
import com.faire.brand.updateBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.admin.endpoint.AdminProductInventoryInsightsAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.admin.AdminProductInventoryInsightsResponse
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class AdminProductInventoryInsightsApiTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var admin: AdminUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        capabilitiesClient.reset()
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setAvailableUnits(5L)
            .build(brand)
        admin = adminUserTesterFactory.create()
        capabilitiesClient.addUserCapability(
            admin.basicUser.token!!.toToken<USER>(),
            CapabilityEnum.READ_CATALOG_PRODUCTS,
        )
    }

    @Test
    fun `admin with READ_CATALOG_PRODUCTS returns 200 with product insight`() {
        val response = admin.getProductInventoryInsights(product.token!!)

        assertThat(response.brandToken).isEqualTo(brand.token.id)
        val productInsight = requireNotNull(response.productInsight)
        assertThat(productInsight.productToken).isEqualTo(product.token)
        assertThat(productInsight.optionInsights).hasSize(product.options.size)
        assertThat(response.appliedThresholds).isNotNull()
    }

    @Test
    fun `admin with READ_CATALOG_PRODUCTS gets 404 for non-existent product`() {
        val unknownToken = Token.generate<PRODUCT>()
        assertThatThrownBy {
            admin.getProductInventoryInsights(unknownToken.id)
        }.isNotFound()
    }

    @Test
    fun `appliedThresholds uses brand lowStockLeadTimeDays override instead of global setting`() {
        val brandLowStockLeadTimeDays = 30
        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(lowStockLeadTimeDays = brandLowStockLeadTimeDays)
        }

        val response = admin.getProductInventoryInsights(product.token!!)

        val thresholds = requireNotNull(response.appliedThresholds)
        assertThat(thresholds.lowStockDaysOfSupplyThreshold).isEqualTo(brandLowStockLeadTimeDays.toDouble())
    }
}

private fun AdminUserTester.getProductInventoryInsights(
    productToken: String,
): AdminProductInventoryInsightsResponse {
    return action<AdminProductInventoryInsightsAction>().getProductInventoryInsights(
        productToken = productToken.toToken(),
    )
}
