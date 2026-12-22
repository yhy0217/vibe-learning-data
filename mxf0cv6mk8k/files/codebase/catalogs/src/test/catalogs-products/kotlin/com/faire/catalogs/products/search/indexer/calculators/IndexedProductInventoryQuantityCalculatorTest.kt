package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductInventoryQuantityCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.InventoryQuantityUpdateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductInventoryQuantityCalculatorTest {
    private val session: ReadSession = mockk()
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader = mockk()
    private val calculator = IndexedProductInventoryQuantityCalculator(combinedInventoryQuantityReader)

    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `product with no tracked options has null on-hand and available totals`() {
        val dbProduct = seedProduct(session, Token.generate<PRODUCT_OPTION>() to null)

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        with(result) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(totalOnHandQuantity).isNull()
            assertThat(totalAvailableQuantity).isNull()
        }
    }

    @Test
    fun `single tracked option returns its on-hand quantity as the total`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = seedProduct(session, optionToken to onHandQuantities(20L))

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalOnHandQuantity).isEqualTo(20L)
    }

    @Test
    fun `multiple tracked options are summed into the total on-hand quantity`() {
        val option1 = Token.generate<PRODUCT_OPTION>()
        val option2 = Token.generate<PRODUCT_OPTION>()
        val dbProduct = seedProduct(session, option1 to onHandQuantities(100L), option2 to onHandQuantities(99L))

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalOnHandQuantity).isEqualTo(199L)
    }

    @Test
    fun `options that are all untracked yield a null total on-hand quantity`() {
        val option1 = Token.generate<PRODUCT_OPTION>()
        val option2 = Token.generate<PRODUCT_OPTION>()
        val dbProduct = seedProduct(session, option1 to untrackedQuantities(), option2 to untrackedQuantities())

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalOnHandQuantity).isNull()
    }

    @Test
    fun `out-of-stock option is calculated as zero on-hand units`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = seedProduct(session, optionToken to onHandQuantities(0L))

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalOnHandQuantity).isEqualTo(0L)
    }

    @Test
    fun `out-of-stock option alongside an untracked option is calculated as zero on-hand units`() {
        val trackedToken = Token.generate<PRODUCT_OPTION>()
        val untrackedToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = seedProduct(session, trackedToken to onHandQuantities(0L), untrackedToken to null)

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalOnHandQuantity).isEqualTo(0L)
    }

    @Test
    fun `available quantity is the sum of each option's on-hand minus committed quantity`() {
        val option1 = Token.generate<PRODUCT_OPTION>()
        val option2 = Token.generate<PRODUCT_OPTION>()
        val option1Quantities = OptionInventoryQuantities(
            onHand = InventoryQuantity.Quantity(100L),
            committed = InventoryQuantity.Quantity(10L),
        )
        val dbProduct = seedProduct(session, option1 to option1Quantities, option2 to onHandQuantities(99L))

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalAvailableQuantity).isEqualTo(189L)
    }

    @Test
    fun `oversold option is calculated as a negative on-hand quantity`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val dbProduct = seedProduct(session, optionToken to onHandQuantities(-9L))

        val result = calculator.calculate(session, dbProduct) as InventoryQuantityUpdateProduct

        assertThat(result.totalOnHandQuantity).isEqualTo(-9L)
    }

    /**
     * Builds a mocked product with one option per [quantitiesByOption] entry, and registers
     * [combinedInventoryQuantityReader] to return the given quantities for [session]. A `null` quantity means the
     * reader has no row for that option (i.e. the option is untracked).
     */
    private fun seedProduct(
        session: ReadSession,
        vararg quantitiesByOption: Pair<Token<PRODUCT_OPTION>, OptionInventoryQuantities?>,
    ): DbCatalogProduct {
        val options = quantitiesByOption.map { (optionToken, _) ->
            mockk<DbCatalogProductOption>(relaxed = true) {
                every { token } returns optionToken
            }
        }
        val quantitiesByToken = quantitiesByOption.mapNotNull { (optionToken, quantities) ->
            quantities?.let { optionToken to it }
        }.toMap()
        every {
            combinedInventoryQuantityReader.getCombinedQuantitiesInSession(session, quantitiesByOption.mapToSet { it.first })
        } returns quantitiesByToken

        return mockk(relaxed = true) {
            every { token } returns productToken
            every { getNonDeletedOptions() } returns options
        }
    }

    private fun onHandQuantities(quantity: Long): OptionInventoryQuantities = OptionInventoryQuantities(
        onHand = InventoryQuantity.Quantity(quantity),
        committed = InventoryQuantity.Quantity.Zero,
    )

    private fun untrackedQuantities(): OptionInventoryQuantities = OptionInventoryQuantities(
        onHand = InventoryQuantity.Untracked,
        committed = InventoryQuantity.Quantity.Zero,
    )
}
