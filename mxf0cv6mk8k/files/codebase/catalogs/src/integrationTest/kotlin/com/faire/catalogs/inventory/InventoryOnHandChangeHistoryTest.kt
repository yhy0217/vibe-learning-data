package com.faire.catalogs.inventory

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.product_change_history.ProductChangeHistoryTestHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LOCATION_TABLE = "product_option_location_on_hand_inventory_units"

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryOnHandChangeHistoryTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var changeHistoryTestHelper: ProductChangeHistoryTestHelper

    @Inject
    private lateinit var locationFactory: DbInventoryLocation.Factory

    @Inject
    private lateinit var locationOnHandFactory: DbCatalogsProductOptionLocationOnHandInventoryUnit.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    @RunJobs
    fun `logs the Faire-managed location row only when multi-location is enabled`() {
        val brandLocationToken = seedLocation(InventoryLocationManagedBy.BRAND)
        val faireLocationToken = seedLocation(InventoryLocationManagedBy.FAIRE)
        seedRow(brandLocationToken)
        seedRow(faireLocationToken)

        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brandToken.id)
        with(updateOnHand(listOf(brandLocationToken, faireLocationToken), Quantity(8)).single()) {
            assertThat(entityTableName).isEqualTo(LOCATION_TABLE)
            assertThat(fieldType).isEqualTo(ON_HAND_INVENTORY)
            assertThat(afterValue).contains("8")
            assertThat(inventoryLocationToken).isEqualTo(brandLocationToken)
        }

        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, brandToken.id)
        val flagOnChanges = updateOnHand(listOf(brandLocationToken, faireLocationToken), Quantity(9))
        assertThat(flagOnChanges.map { it.inventoryLocationToken })
            .containsExactlyInAnyOrder(brandLocationToken, faireLocationToken)
    }

    private fun updateOnHand(
        locationTokens: List<Token<INVENTORY_LOCATION>>,
        quantity: Quantity,
    ): List<ProductChangeHistoryTestHelper.RecordedChange> {
        val baseline = changeHistoryTestHelper.recordedChangesFor(productToken)
        transactor.callPrimary { session ->
            for (locationToken in locationTokens) {
                ProductOptionLocationOnHandInventoryUnitQueries
                    .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                        session = session,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = locationToken,
                    )!!.onHandUnits = quantity
            }
        }
        return changeHistoryTestHelper.recordedChangesFor(productToken) - baseline.toSet()
    }

    private fun seedLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            locationFactory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "$managedBy location",
                managedBy = managedBy,
            ).token
        }
    }

    private fun seedRow(inventoryLocationToken: Token<INVENTORY_LOCATION>) {
        transactor.callPrimary { session ->
            locationOnHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }
}
