package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.fulfillment.jobs.FulfillmentDeactivateVendorVariantJobHandler
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentDeactivateVendorVariantJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.shipping.fulfillment.service.VendorBundleComponent
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobBundleDefinition
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant.Companion.STATUS_ID_INACTIVE
import com.faire.vendor.shipbob.models.ShipbobInventoryLevelItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val COMMON_CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
    productToken = "p_abc123".toToken(),
    name = "Test Product",
    unitMultiplier = 1,
    madeInCountry = null,
    options = listOf(
        FulfillmentCreateProductOption(
            productOptionToken = "po_a1b2c3".toToken(),
            name = "Test Option",
            hasTesters = false,
            sku = "TEST-SKU",
            gtin = "TEST-GTIN",
            tariffCode = "1234567890",
        ),
    ),
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobFulfillmentVendorClientIntegrationTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var shipbobFulfillmentVendorClient: ShipbobFulfillmentVendorClient

    @Inject
    private lateinit var deactivateVendorVariantJobHandler: FulfillmentDeactivateVendorVariantJobHandler

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = "b_abc123".toToken()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
    }

    @Test
    fun `updateVendorProduct successfully updates an existing product`() {
        // Given - A product already exists in ShipBob
        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST,
        )

        // When - Updating the base product details
        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Updated Test Product",
                unitMultiplier = 2,
                madeInCountry = null,
                options = listOf(),
            ),
        )

        // Then - The product is updated successfully
        val updatedProduct = shipbobServiceApi.getProducts().single()
        assertThat(updatedProduct.name).isEqualTo("Case of 2 Updated Test Product")
    }

    @Test
    fun `updateVendorProduct will create new product variants when updating a product`() {
        // Given - A product already exists in ShipBob
        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST,
        )

        // When - Updating the product with new variants
        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Updated Test Product",
                unitMultiplier = 2,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = "po_newvariant".toToken(),
                        name = "New Variant",
                        hasTesters = false,
                        sku = "NEW-SKU",
                        gtin = "NEW-GTIN",
                        tariffCode = "0987654321",
                    ),
                ),
            ),
        )

        // Then - The product is updated successfully
        val updatedProduct = shipbobServiceApi.getProducts().single()
        assertThat(updatedProduct.variants).hasSize(2)
        val newVariant = updatedProduct.variants.firstOrNull { it.sku == "po_newvariant" }
        assertThat(newVariant).isNotNull()

        // Also validate that the mappings were stored in the DB
        transactor.callPrimary { session ->
            val dbMatches = FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(COMMON_CREATE_PRODUCT_REQUEST.productToken),
            )
            assertThat(dbMatches).hasSize(3)
            assertThat(dbMatches.mapNotNull { it.productOptionToken?.id }).containsExactlyInAnyOrder("po_a1b2c3", "po_newvariant")
        }
    }

    @Test
    fun `updates an existing ShipBob variant and deactivates it through the job handler`() {
        val productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken
        val productOptionToken = COMMON_CREATE_PRODUCT_REQUEST.options.single().productOptionToken

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST,
        )
        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = productToken,
                name = "Updated Test Product",
                unitMultiplier = 2,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Updated Variant",
                        hasTesters = false,
                        sku = null,
                        gtin = null,
                        tariffCode = null,
                    ),
                ),
            ),
        )

        val updatedVariant = shipbobServiceApi.getProducts().single().variants.single()
        with(updatedVariant) {
            assertThat(sku).isEqualTo(productOptionToken.id)
            assertThat(name).isEqualTo("Case of 2 Updated Variant | Updated Test Product")
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            deactivateVendorVariantJobHandler.handle(
                FulfillmentDeactivateVendorVariantJob(
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                ),
            )
        }

        assertThat(result.succeeded).isTrue()
        assertThat(shipbobServiceApi.getVariantStatusId(updatedVariant.id)).isEqualTo(STATUS_ID_INACTIVE)
    }

    @Test
    fun `updateVendorProduct creates tester product when testers are enabled on existing product`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        shipbobFulfillmentVendorClient.createVendorProduct(
            brandToken = brandToken,
            product = COMMON_CREATE_PRODUCT_REQUEST.copy(
                options = listOf(
                    COMMON_CREATE_PRODUCT_REQUEST.options.first().copy(
                        productOptionToken = productOptionToken,
                    ),
                ),
            ),
        )

        shipbobFulfillmentVendorClient.updateVendorProduct(
            brandToken = brandToken,
            product = FulfillmentUpdateProductRequest(
                productToken = COMMON_CREATE_PRODUCT_REQUEST.productToken,
                name = "Test Product",
                unitMultiplier = 1,
                madeInCountry = null,
                options = listOf(
                    FulfillmentUpdateProductOption(
                        productOptionToken = productOptionToken,
                        name = "Test Option",
                        hasTesters = true,
                        sku = "TEST-SKU",
                        gtin = "TEST-GTIN",
                        tariffCode = "1234567890",
                    ),
                ),
            ),
        )

        val allProducts = shipbobServiceApi.getProducts()
        assertThat(allProducts).hasSize(2)

        val testerProduct = allProducts.single { it.name == "Test Product - Tester" }
        with(testerProduct.variants.single()) {
            assertThat(name).isEqualTo("Test Option - Tester")
            assertThat(sku).isEqualTo("tester-${productOptionToken.id}")
            assertThat(gtin).isEqualTo("tester-TEST-GTIN")
        }
    }

    @Test
    fun `fetchBundleComponentInventory resolves Faire and non-Faire components and returns fresh on-hand`() {
        val bundleInventoryId = 999L
        val faireOptionToken = Token.generate<PRODUCT_OPTION>()
        val faireComponentInventoryId = 111L
        val nonFaireSku = "envelope-sku"
        val nonFaireInventoryId = 222L

        // Faire-product component: resolvable via its stored vendor match (option token -> inventory id).
        createVendorMatch(productOptionToken = faireOptionToken, vendorInventoryId = faireComponentInventoryId.toString())
        // Non-Faire component: resolvable via listProducts(SKU=...).
        shipbobServiceApi.addProduct(sku = nonFaireSku, inventoryId = nonFaireInventoryId)
        // Fresh on-hand for both components (the bundle's own stock is reported as 0).
        addInventoryLevel(inventoryId = faireComponentInventoryId.toInt(), sku = faireOptionToken.id, onHand = 10)
        addInventoryLevel(inventoryId = nonFaireInventoryId.toInt(), sku = nonFaireSku, onHand = 100)

        shipbobServiceApi.addBundleProduct(
            inventoryId = bundleInventoryId,
            sku = "po_bundle",
            bundleDefinition = listOf(
                ShipbobBundleDefinition(productId = 1, variantId = 2, variantSku = faireOptionToken.id, quantity = 2),
                ShipbobBundleDefinition(productId = 3, variantId = 4, variantSku = nonFaireSku, quantity = 1),
            ),
        )

        val bundle = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobFulfillmentVendorClient.fetchBundleComponentInventory(brandToken)
        }.single()

        assertThat(bundle.bundleVendorInventoryId).isEqualTo(bundleInventoryId.toString())
        assertThat(bundle.bundleVendorSku).isEqualTo("po_bundle")
        assertThat(bundle.components).containsExactlyInAnyOrder(
            VendorBundleComponent(quantityPerBundle = 2, onHandQuantity = 10, vendorSku = faireOptionToken.id),
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 100, vendorSku = nonFaireSku),
        )
    }

    @Test
    fun `fetchBundleComponentInventory returns zero on-hand for an unresolved component`() {
        shipbobServiceApi.addBundleProduct(
            inventoryId = 999L,
            bundleDefinition = listOf(
                ShipbobBundleDefinition(productId = 1, variantId = 2, variantSku = "unknown-sku", quantity = 1),
            ),
        )

        val bundle = actionScopedRequestInformationProvider.enteringActionScope {
            shipbobFulfillmentVendorClient.fetchBundleComponentInventory(brandToken)
        }.single()

        assertThat(bundle.components).containsExactly(
            VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 0, vendorSku = "unknown-sku"),
        )
    }

    private fun createVendorMatch(productOptionToken: Token<PRODUCT_OPTION>, vendorInventoryId: String) {
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.createOrUpdate(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate<PRODUCT>(),
                productOptionToken = productOptionToken,
                vendorProductId = vendorInventoryId,
                vendorInventoryId = vendorInventoryId,
                syncedAt = clock.currentDateTime(),
            )
        }
    }

    private fun addInventoryLevel(inventoryId: Int, sku: String, onHand: Int) {
        shipbobServiceApi.addInventoryLevel(
            ShipbobInventoryLevelItem(
                inventoryId = inventoryId,
                name = sku,
                sku = sku,
                totalOnHandQuantity = onHand,
                totalCommittedQuantity = 0,
                totalFulfillableQuantity = 0,
                totalSellableQuantity = 0,
                totalBackorderedQuantity = 0,
                totalAwaitingQuantity = 0,
                totalExceptionQuantity = 0,
                totalInternalTransferQuantity = 0,
            ),
        )
    }
}
