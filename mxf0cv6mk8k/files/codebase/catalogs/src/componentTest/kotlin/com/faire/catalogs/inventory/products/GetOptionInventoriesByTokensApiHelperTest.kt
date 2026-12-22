package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.products.endpoint.GetOptionInventoriesByTokensApiHelper
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.InventoryLocation
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class GetOptionInventoriesByTokensApiHelperTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var getOptionInventoriesByTokensApiHelper: GetOptionInventoriesByTokensApiHelper

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var faireLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true)

        brand = fixture.seedBrandAndSignIn()
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        productToken = product.token!!.toToken()
        productOptionToken = product.options.single().token!!.toToken()

        brandLocationToken = findOrCreateLocation(InventoryLocationManagedBy.BRAND)
        faireLocationToken = findOrCreateLocation(InventoryLocationManagedBy.FAIRE)

        resetAt(brandLocationToken, onHand = 10, committed = 1, changeSource = null)
        resetAt(
            inventoryLocationToken = faireLocationToken,
            onHand = 70,
            committed = 2,
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
        )
    }

    @Test
    fun `returns quantities at every location and keeps the existing quantities on the brand location`() {
        val response = getOptionInventoriesByTokensApiHelper.getOptionInventoriesByTokens(setOf(productOptionToken))

        with(response.inventoriesByProductOptionToken.getValue(productOptionToken.id)) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(10)
            assertThat(availableQuantity!!.quantity).isEqualTo(9)
        }
        assertThat(response.inventoryLocations.map { it.inventoryLocationToken to it.managedBy })
            .containsExactlyInAnyOrder(
                brandLocationToken.id to InventoryLocation.ManagedBy.BRAND,
                faireLocationToken.id to InventoryLocation.ManagedBy.FAIRE,
            )
        val quantitiesByLocation = response.locationInventoriesByProductOptionToken
            .getValue(productOptionToken.id)
            .quantitiesByInventoryLocationToken
        with(quantitiesByLocation.getValue(brandLocationToken.id)) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(10)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(9)
        }
        with(quantitiesByLocation.getValue(faireLocationToken.id)) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(70)
            assertThat(committedQuantity!!.quantity).isEqualTo(2)
            assertThat(availableQuantity!!.quantity).isEqualTo(68)
        }
    }

    @Test
    fun `returns only the brand location quantities when multi-location is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brand.token.id)

        val response = getOptionInventoriesByTokensApiHelper.getOptionInventoriesByTokens(setOf(productOptionToken))

        assertThat(response.inventoriesByProductOptionToken.getValue(productOptionToken.id).onHandQuantity!!.quantity)
            .isEqualTo(10)
        assertThat(response.inventoryLocations).isEmpty()
        assertThat(response.locationInventoriesByProductOptionToken).isEmpty()
    }

    private fun findOrCreateLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> =
        transactor.callPrimary { session ->
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(session, brand.token, managedBy)?.token
                ?: inventoryLocationFactory.create(
                    session = session,
                    brandToken = brand.token,
                    brandShippingOriginToken = Token.generate(),
                    displayName = managedBy.name,
                    managedBy = managedBy,
                ).token
        }

    private fun resetAt(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: Long,
        committed: Long,
        changeSource: ProductCreationSource?,
    ) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_${inventoryLocationToken.id}",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(onHand),
                    committedQuantity = InventoryQuantity.Quantity(committed),
                ),
            ),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }
}
