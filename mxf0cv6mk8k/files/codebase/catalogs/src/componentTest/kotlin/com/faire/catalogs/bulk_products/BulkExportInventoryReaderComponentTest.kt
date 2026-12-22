package com.faire.catalogs.bulk_products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BulkExportInventoryReader
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.FULFILLED_BY_FAIRE
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val ON_HAND = Quantity(10)
private val COMMITTED = Quantity(4)
private val FAIRE_LOCATION_WRITER = ProductCreationSource(
    createdBy = null,
    createdByUserToken = null,
    createdWith = FULFILLED_BY_FAIRE,
)

private object BulkExportInventoryReaderComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BulkExportInventoryReaderComponentTest {
    @MiskTestModule
    private val module = BulkExportInventoryReaderComponentTestModule

    @Inject
    private lateinit var reader: BulkExportInventoryReader

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    private lateinit var product: Product
    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .setProductOptions(
                listOf(ProductOption(name = "Option", variations = listOf(ProductVariation("Option", "Option")))),
            )
            .build(brand)
        optionToken = product.options.single().token!!.toToken()
    }

    @Test
    fun `reads available units as on hand minus committed`() {
        resetInventory(OptionQuantity(optionToken, onHandQuantity = ON_HAND, committedQuantity = COMMITTED))

        assertThat(reader.getCombinedAvailableUnits(listOf(product)))
            .isEqualTo(mapOf(optionToken to ON_HAND - COMMITTED))
    }

    @Test
    fun `sums available units across BRAND and FAIRE-managed locations`() {
        resetLocationInventory(seedInventoryLocation(InventoryLocationManagedBy.BRAND), Quantity(0))
        resetLocationInventory(seedInventoryLocation(InventoryLocationManagedBy.FAIRE), Quantity(5))

        assertThat(reader.getCombinedAvailableUnits(listOf(product))).isEqualTo(mapOf(optionToken to Quantity(5)))
        assertThat(reader.getBrandLocationAvailableUnits(brand.token, listOf(product)))
            .isEqualTo(mapOf(optionToken to Quantity(0)))
    }

    @Test
    fun `reads untracked inventory as untracked`() {
        resetInventory(OptionQuantity(optionToken, onHandQuantity = InventoryQuantity.Untracked, committedQuantity = null))

        assertThat(reader.getCombinedAvailableUnits(listOf(product)))
            .isEqualTo(mapOf(optionToken to InventoryQuantity.Untracked))
    }

    @Test
    fun `omits options that do not exist`() {
        resetInventory(OptionQuantity(optionToken, onHandQuantity = ON_HAND, committedQuantity = COMMITTED))
        val unknownProduct = Product(
            token = Token.generate<PRODUCT>().id,
            options = listOf(ProductOption(token = Token.generate<PRODUCT_OPTION>().id)),
        )

        assertThat(reader.getCombinedAvailableUnits(listOf(product, unknownProduct)))
            .isEqualTo(mapOf(optionToken to ON_HAND - COMMITTED))
    }

    @Test
    fun `reads nothing for products without options`() {
        assertThat(reader.getCombinedAvailableUnits(listOf(Product(token = Token.generate<PRODUCT>().id)))).isEmpty()
    }

    private fun seedInventoryLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            when (managedBy) {
                InventoryLocationManagedBy.BRAND -> inventoryLocationService.findOrCreate(session, brand.token)
                InventoryLocationManagedBy.FAIRE -> inventoryLocationService.create(
                    session = session,
                    brandToken = brand.token,
                    brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                    managedBy = managedBy,
                )
            }.token
        }
    }

    private fun resetLocationInventory(inventoryLocationToken: Token<INVENTORY_LOCATION>, onHand: Quantity) {
        inventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "seed-$optionToken-$inventoryLocationToken",
            productToken = product.token!!.toToken(),
            quantities = listOf(OptionQuantity(optionToken, onHandQuantity = onHand, committedQuantity = null)),
            changeSource = FAIRE_LOCATION_WRITER,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun resetInventory(quantity: OptionQuantity) {
        inventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "seed-${quantity.productOptionToken}-${quantity.onHandQuantity}",
            productToken = product.token!!.toToken(),
            quantities = listOf(quantity),
        )
    }
}
