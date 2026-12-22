package com.faire.catalogs.false_oos.service

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object RealFalseOosInventoryDataLoaderComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RealFalseOosInventoryDataLoaderComponentTest {
    @MiskTestModule
    private val module = RealFalseOosInventoryDataLoaderComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var onHandProductInventoryService: OnHandProductInventoryService

    @Inject
    private lateinit var dataLoader: RealFalseOosInventoryDataLoader

    @Test
    fun `counts on-hand units at the faire location`() {
        val brand = brandBuilderProvider.get().build()
        val faireLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }
        val product = productBuilderProvider.get().setAvailableUnits(0).build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            onHandProductInventoryService.resetOnHandUnitsInSession(
                session = session,
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                productOptionToken = optionToken,
                onHandQuantity = Quantity(5),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
                inventoryLocationToken = faireLocationToken,
            )
        }

        val inventory = dataLoader.loadInventoryByProductOptionToken(listOf(optionToken)).getValue(optionToken)

        assertThat(inventory.onHandInventory).isEqualTo(Quantity(5).toProto())
    }
}
