package com.faire.layout_compiler.product_tiles

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.brand.createShopPreferences
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.PromotedTypeList
import com.faire.scope.LegacyRenderingConfig
import com.faire.scope.LegacyRenderingConfig.DISCOVER
import com.faire.scope.LegacyRenderingConfig.EVALUATE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

/**
 * Standalone availability-info tests extracted from [GenericLayoutLeanProductTileAdapterTest] to
 * keep the base test class under the LargeClass detekt threshold. Uses the same fixtures and
 * producer as the main suite but does not extend it, so only these tests run (no inherited
 * tests and no duplicate suite execution).
 */
@TagProductArea(ProductArea.PRODUCT_TILE)
@MiskTest(startService = true)
internal class GenericLayoutLeanProductTileAdapterAvailabilityInfoTest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = "Coffee Brand",
            firstOrderMinimumAmountCents = 200_00,
            reorderMinimumAmountCents = 100_00,
            shipsFromCountry = Country.USA,
            forbidsOnlineOnlyRetailers = true,
            initialProductCount = 0,
        )
    }

    private fun toProductTileDataWithBrands(
        layoutProducts: List<LayoutProduct>,
        renderingConfig: LegacyRenderingConfig,
    ): ProductTileDataWithBrands =
        layoutRpcProductTileDataWithBrandsProducerGraph.produce(
            productTokens = layoutProducts.map { it.token!!.toToken() },
            productsAlreadyEnhanced = false,
            productsByRenderingConfig = mapOf(renderingConfig to layoutProducts.map { it.token!!.toToken() }),
            retrievalAndRankingDebugInfo = null,
            shouldComputeBrandRatings = true,
            products = layoutProducts.map { createProduct(it.token!!.toToken()) },
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )

    private fun createProduct(token: Token<PRODUCT>): ProductForEnrichment {
        val rpcProduct = RpcProductProto(
            token = token.id,
            isPromoted = false,
            promotedTypeList = PromotedTypeList(promotedTypes = listOf()),
            productCandidateId = null,
        )
        return ProductForEnrichment.fromProto(rpcProduct)
    }

    @Test
    fun `for the default product, availabilityInfo is null`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isNull()
        assertThat(evaluateProductTile.availabilityInfo).isNull()
    }

    @Test
    fun `when product is out of stock, availabilityInfo is set correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Out of stock")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Out of stock")
    }

    @Test
    fun `when product is out of stock and allowSalesWhenOutOfStock availabilityInfo is null`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            allowSalesWhenOutOfStock = true,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isNull()
        assertThat(evaluateProductTile.availabilityInfo).isNull()
    }

    @Test
    fun `when product is unavailable, availabilityInfo is set correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Unavailable")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Unavailable")
    }

    @Test
    fun `when product is discontinued, availabilityInfo is set correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Discontinued")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Discontinued")
    }

    @Test
    fun `when product is sold by item and has low inventory, availabilityInfo is set correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            unitMultiplier = 1,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
        )
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(5))

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Only 5 left")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Only 5 left")
    }

    @Test
    fun `when product is sold by cases and has low inventory, availabilityInfo is set correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            unitMultiplier = 5,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
        )
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(25))

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Only 5 cases left")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Only 5 cases left")
    }

    @Test
    fun `when product is sold by cases and has one case left in inventory, availabilityInfo is set correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            unitMultiplier = 5,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
        )
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(5))

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Only 1 case left")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Only 1 case left")
    }

    @Test
    fun `when product has low inventory and allowSalesWhenOutOfStock availabilityInfo is null`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            unitMultiplier = 1,
            allowSalesWhenOutOfStock = true,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
        )
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(5))

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isNull()
        assertThat(evaluateProductTile.availabilityInfo).isNull()
    }

    @Test
    fun `when product has mixed ship dates, availabilityInfo is set correctly`() {
        // Otherwise retailer must be verified to see preorderable products
        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )

        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            preorderable = true,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(5),
            expectedShipWindowDays = 30,
            variations = mapOf("size" to "s"),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(10),
            expectedShipWindowDays = 30,
            variations = mapOf("size" to "m"),
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }
        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Multiple ship dates")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Multiple ship dates")
    }

    @Test
    fun `when product is preorderable, availabilityInfo is set correctly`() {
        // Otherwise retailer must be verified to see preorderable products
        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )

        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = true,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }
        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo).isEqualTo("Preorder")
        assertThat(evaluateProductTile.availabilityInfo).isEqualTo("Preorder")
    }

    @Test
    fun `availabilityInfo gets translated for different locales`() {
        val retailerUser = retailerUserTesterFactory.create(language = FRENCH.language)

        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = DISCOVER,
            ).products[DISCOVER].orEmpty().single()
        }
        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                renderingConfig = EVALUATE,
            ).products[EVALUATE].orEmpty().single()
        }

        assertThat(discoverProductTile.availabilityInfo)
            .isEqualTo(stringTranslator.get(FRENCH, "product_details_subtext.out_of_stock"))
        assertThat(evaluateProductTile.availabilityInfo)
            .isEqualTo(stringTranslator.get(FRENCH, "product_details_subtext.out_of_stock"))
    }
}
