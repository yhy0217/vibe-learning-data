package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductOptionInventoryUnitTable
import com.faire.layout.persistence.DbProductOptionTable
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
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class AvailableInventoryChangeEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `syncing product option inventory units works`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        val productOption = testSetupHelper.createProductOption(product.token, brandToken = brand.token)

        // The product option replication event has no inventory information in it, so we won't get any info if we load
        // inventory before the inventory events arrive.
        assertThat(getInventoryQuantity(productOption.token)).isNull()
        assertThat(getAvailableUnitsFromProductOption(productOption.token)).isNull()

        testSetupHelper.setProductOptionAvailableQuantity(productOption, InventoryQuantity.Quantity(34))
        assertThat(getInventoryQuantity(productOption.token)).isQuantity(34L)
        assertThat(getAvailableUnitsFromProductOption(productOption.token)).isEqualTo(34L)

        testSetupHelper.setProductOptionAvailableQuantity(productOption, InventoryQuantity.Untracked)
        assertThat(getInventoryQuantity(productOption.token)).isUntracked()
        assertThat(getAvailableUnitsFromProductOption(productOption.token)).isNull()
    }

    private fun getInventoryQuantity(productOptionToken: Token<PRODUCT_OPTION>): InventoryQuantity? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductOptionInventoryUnitTable) { optionsInventoryUnits ->
                addEq(optionsInventoryUnits.productOptionToken, productOptionToken)
                project(optionsInventoryUnits.availableUnits)
            }.uniqueResult()
        }
    }

    private fun getAvailableUnitsFromProductOption(productOptionToken: Token<PRODUCT_OPTION>): Long? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductOptionTable) { options ->
                addEq(options.token, productOptionToken)
            }.uniqueResult()
                ?.productOptionInventoryUnits
                ?.singleOrNull()
                ?.availableUnits
                ?.getQuantityOrNull()
        }
    }
}
