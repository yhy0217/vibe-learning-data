package com.faire.catalogs.bulk_products

import com.faire.api.ApiException
import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride.SheetArg
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.SharedErrorSheetArgsResolver
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductOptionPriceConstraints
import com.faire.taxes.TariffCodeValidator
import com.faire.xlsx.columns.EditablePriceColumn
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private const val MAX_RETAIL_PRICE_CENTS = 10_000_00L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class SharedErrorSheetArgsResolverTest {
    private val productOptionPriceConstraints = mockk<ProductOptionPriceConstraints> {
        every { getMaxRetailPrice(any(), any()) } answers { moneyOf(MAX_RETAIL_PRICE_CENTS, secondArg<CurrencyUnit>()) }
    }
    private val bulkUploaderLocalizedStrings = mockk<BulkUploaderLocalizedStrings> {
        every {
            formatMaxRetailPrice(moneyOf(MAX_RETAIL_PRICE_CENTS, CurrencyUnit.CAD), CurrencyUnit.CAD)
        } returns "CA$10,000"
    }
    private val tariffCodeValidator = mockk<TariffCodeValidator> {
        every { normalizeHs6Code(any()) } answers { firstArg<String>().filter { it.isDigit() }.take(6) }
        every { findInvalidCodes(listOf("711719", "711720", "711721")) } returns listOf("711720", "711721")
        every { findInvalidCodes(listOf("111111", "222222")) } returns listOf()
    }
    private val resolver = SharedErrorSheetArgsResolver(
        stringTranslator = FakeEnglishStringTranslator(),
        bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
        productOptionPriceConstraints = productOptionPriceConstraints,
        tariffCodeValidator = tariffCodeValidator,
    )

    @Test
    fun `tariff code is the only code in the rows, ignoring blank cells`() {
        val sheetRows = rows({ tariffCode = " 999999" }, { tariffCode = "999999" }, { tariffCode = "" }, {})

        assertThat(resolver.resolve(SheetArg.TARIFF_CODE, sheetRows)).containsExactly("999999", 1)
    }

    @Test
    fun `tariff code written two ways counts as one code`() {
        val sheetRows = rows({ tariffCode = "7117.20" }, { tariffCode = "711720" }, { tariffCode = "7117201" })

        assertThat(resolver.resolve(SheetArg.TARIFF_CODE, sheetRows)).containsExactly("7117.20", 1)
    }

    @Test
    fun `tariff codes that differ name the ones flagged invalid`() {
        val sheetRows = rows(
            { tariffCode = "711719" },
            { tariffCode = "711720" },
            { tariffCode = "711721" },
            { tariffCode = "711720" },
        )

        assertThat(resolver.resolve(SheetArg.TARIFF_CODE, sheetRows)).containsExactly("711720, 711721", 2)
    }

    @Test
    fun `tariff codes that differ have no value when none is flagged invalid`() {
        val sheetRows = rows({ tariffCode = "111111" }, { tariffCode = "222222" })

        assertThat(resolver.resolve(SheetArg.TARIFF_CODE, sheetRows)).isNull()
    }

    @Test
    fun `tariff code has no value when every cell is blank`() {
        assertThat(resolver.resolve(SheetArg.TARIFF_CODE, rows({ tariffCode = "" }, {}))).isNull()
    }

    @Test
    fun `non positive price names the column that holds it and skips blank cells`() {
        val sheetRows = rows(
            { wholesalePrice = EditablePriceColumn.BLANK },
            { canadianWholesalePrice = moneyOf(0, CurrencyUnit.CAD) },
        )

        assertThat(resolver.resolve(SheetArg.NON_POSITIVE_WHOLESALE_PRICE_COLUMN, sheetRows))
            .containsExactly("CAD Unit Wholesale Price")
        assertThat(resolver.resolve(SheetArg.NON_POSITIVE_RETAIL_PRICE_COLUMN, sheetRows)).isNull()
    }

    @Test
    fun `retail price over the maximum names the column and its limit`() {
        val sheetRows = rows(
            { retailPrice = moneyOf(MAX_RETAIL_PRICE_CENTS, CurrencyUnit.USD) },
            { canadianRetailPrice = moneyOf(MAX_RETAIL_PRICE_CENTS + 1, CurrencyUnit.CAD) },
        )

        assertThat(resolver.resolve(SheetArg.RETAIL_PRICE_OVER_MAX, sheetRows))
            .containsExactly("CAD Unit Retail Price", "CA$10,000")
    }

    @Test
    fun `retail price over the maximum skips a currency whose limit cannot be looked up`() {
        every { productOptionPriceConstraints.getMaxRetailPrice(any(), CurrencyUnit.USD) } throws
            ApiException.badRequest("Unsupported currency USD")
        val sheetRows = rows(
            { retailPrice = moneyOf(MAX_RETAIL_PRICE_CENTS + 1, CurrencyUnit.USD) },
            { canadianRetailPrice = moneyOf(MAX_RETAIL_PRICE_CENTS + 1, CurrencyUnit.CAD) },
        )

        assertThat(resolver.resolve(SheetArg.RETAIL_PRICE_OVER_MAX, sheetRows))
            .containsExactly("CAD Unit Retail Price", "CA$10,000")
    }

    private fun rows(vararg rowData: ProductOrOptionData.() -> Unit): List<ProductOrOptionDataRow> =
        rowData.mapIndexed { index, data ->
            ProductOrOptionDataRow(
                rowNumber = index,
                productOrOptionData = ProductOrOptionData().apply(data),
                rowGroupHasErrors = false,
            )
        }
}
