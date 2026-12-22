package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.DbProductOptionInventoryUnitTable
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AvailableInventoryChangeEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `syncing product option inventory units works`() {
        val productOption = testSetupHelper.createProductOption("p_fake".toToken())
        assertThat(getInventoryQuantity(productOption.token)).isNull()
        assertThat(getAvailableUnitsFromFlattened(productOption.token)).isUntracked()

        testSetupHelper.setProductOptionAvailableQuantity(productOption, InventoryQuantity.fromNullableLong(34))
        assertThat(getInventoryQuantity(productOption.token)).isQuantity(34L)
        assertThat(getAvailableUnitsFromFlattened(productOption.token)).isQuantity(34L)

        testSetupHelper.setProductOptionAvailableQuantity(productOption, InventoryQuantity.Untracked)
        assertThat(getInventoryQuantity(productOption.token)).isUntracked()
        assertThat(getAvailableUnitsFromFlattened(productOption.token)).isUntracked()
    }

    @Test
    fun `syncing inventory units before product option works`() {
        val brandToken = "b_fake".toToken<BRAND>()
        val productToken = "p_fake".toToken<PRODUCT>()
        val productOptionToken = "po_fake".toToken<PRODUCT_OPTION>()

        assertThat(getInventoryQuantity(productOptionToken)).isNull()
        assertThat(getAvailableUnitsFromFlattened(productOptionToken)).isNull()

        eventBus.simulatePublish(
            AvailableInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                version = 0,
                availableQuantity = InventoryQuantity.fromNullableLong(34),
                updatedAt = clock.currentDateTime(),
            ),
        )
        assertThat(getInventoryQuantity(productOptionToken)).isQuantity(34L)
        // We are still going to create a record in the flattened table, but without the product itself.
        assertThat(getAvailableUnitsFromFlattened(productOptionToken)).isQuantity(34L)
        transactor.callPrimaryReadOnly { session ->
            val flattenedOption = session.createYawnCriteria(DbProductOptionFlattenedTable) { flattenedOptions ->
                addEq(flattenedOptions.token, productOptionToken)
            }.uniqueResult()!!
            with(flattenedOption) {
                assertThat(cartProductOptionFlattened).isNull()
            }
        }

        testSetupHelper.createProductOption(productToken = productToken, token = productOptionToken)
        assertThat(getInventoryQuantity(productOptionToken)).isQuantity(34L)
        assertThat(getAvailableUnitsFromFlattened(productOptionToken)).isQuantity(34L)
    }

    @Test
    fun `syncing inventory units after product option works`() {
        val brandToken = "b_fake".toToken<BRAND>()
        val productToken = "p_fake".toToken<PRODUCT>()
        val productOptionToken = "po_fake".toToken<PRODUCT_OPTION>()

        assertThat(getInventoryQuantity(productOptionToken)).isNull()
        assertThat(getAvailableUnitsFromFlattened(productOptionToken)).isNull()

        testSetupHelper.createProductOption(productToken = productToken, token = productOptionToken)
        assertThat(getInventoryQuantity(productOptionToken)).isNull()
        assertThat(getAvailableUnitsFromFlattened(productOptionToken)).isUntracked()

        // A flattened option is persisted in DB without available units.
        transactor.callPrimaryReadOnly { session ->
            val flattenedOption = session.createYawnCriteria(DbProductOptionFlattenedTable) { flattenedOptions ->
                addEq(flattenedOptions.token, productOptionToken)
            }.uniqueResult()!!
            with(flattenedOption) {
                assertThat(cartProductOptionFlattened).isNotNull()
                assertThat(availableUnits).isUntracked()
            }
        }

        eventBus.simulatePublish(
            AvailableInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                version = 0,
                availableQuantity = InventoryQuantity.fromNullableLong(34),
                updatedAt = clock.currentDateTime(),
            ),
        )
        assertThat(getInventoryQuantity(productOptionToken)).isQuantity(34L)
        assertThat(getAvailableUnitsFromFlattened(productOptionToken)).isQuantity(34L)

        // A flattened option is still in DB.
        transactor.callPrimaryReadOnly { session ->
            val flattenedOption = session.createYawnCriteria(DbProductOptionFlattenedTable) { flattenedOptions ->
                addEq(flattenedOptions.token, productOptionToken)
            }.uniqueResult()!!
            assertThat(flattenedOption.cartProductOptionFlattened).isNotNull()
        }
    }

    private fun getInventoryQuantity(productOptionToken: Token<PRODUCT_OPTION>): InventoryQuantity? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductOptionInventoryUnitTable) { inventoryUnits ->
                addEq(inventoryUnits.productOptionToken, productOptionToken)
                project(inventoryUnits.availableUnits)
            }.uniqueResult()
        }
    }

    private fun getAvailableUnitsFromFlattened(productOptionToken: Token<PRODUCT_OPTION>): InventoryQuantity? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductOptionFlattenedTable) { flattenedOptions ->
                addEq(flattenedOptions.token, productOptionToken)
                project(flattenedOptions.availableUnits)
            }.uniqueResult()
        }
    }
}
