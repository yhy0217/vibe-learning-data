package com.faire.catalogs.product_change_history.reading.parsers

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.persistence.queries.ProductOptionPriceCurrencyQueries
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldParseResult
import com.faire.catalogs.product_change_history.service.reading.parsers.PriceFieldParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class PriceFieldParserTest {

    private val gson = Gson()
    private val mockTransactor = mockk<Transactor>()
    private val parser = PriceFieldParser(mockTransactor, gson)

    @BeforeEach
    fun setup() {
        mockkObject(ProductOptionPriceCurrencyQueries)
        // Set up transactor to execute the lambda
        every {
            mockTransactor.callPrimaryReadOnly<Any?>(any(), any())
        } answers {
            val lambda = secondArg<(ReadSession) -> Any?>()
            lambda(mockk())
        }
    }

    @AfterEach
    fun teardown() {
        unmockkAll()
    }

    @Test
    fun `parseFieldChange returns price change with valid currency and values`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(123)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = 1000L,
            afterValue = 1500L,
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns CurrencyUnit.USD

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.priceChange).isNotNull()
        assertThat(fieldChange.priceChange!!.oldValue?.amountCents).isEqualTo(1000)
        assertThat(fieldChange.priceChange!!.oldValue?.currency).isEqualTo("USD")
        assertThat(fieldChange.priceChange!!.newValue?.amountCents).isEqualTo(1500)
        assertThat(fieldChange.priceChange!!.newValue?.currency).isEqualTo("USD")
    }

    @Test
    fun `parseFieldChange returns null when currency is not found`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(123)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = 1000L,
            afterValue = 1500L,
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns null

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
    }

    @Test
    fun `parseFieldChange handles null beforeValue`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(123)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = null,
            afterValue = 1500L,
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns CurrencyUnit.EUR

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.priceChange!!.oldValue).isNull()
        assertThat(fieldChange.priceChange!!.newValue?.amountCents).isEqualTo(1500)
        assertThat(fieldChange.priceChange!!.newValue?.currency).isEqualTo("EUR")
    }

    @Test
    fun `parseFieldChange handles null afterValue`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(123)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = 1000L,
            afterValue = null,
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns CurrencyUnit.GBP

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.priceChange!!.oldValue?.amountCents).isEqualTo(1000)
        assertThat(fieldChange.priceChange!!.oldValue?.currency).isEqualTo("GBP")
        assertThat(fieldChange.priceChange!!.newValue).isNull()
    }

    @Test
    fun `parseFieldChange handles both null values`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(123)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = null,
            afterValue = null,
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns CurrencyUnit.CAD

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.priceChange!!.oldValue).isNull()
        assertThat(fieldChange.priceChange!!.newValue).isNull()
    }

    @Test
    fun `parseFieldChange returns null when entityIdentifier is invalid`() {
        val entry = createEntry(
            entityIdentifier = "invalid-id",
            beforeValue = 1000L,
            afterValue = 1500L,
        )

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
    }

    @Test
    fun `parseFieldChange handles invalid price value format`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(123)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = "not-a-number",
            afterValue = "1500",
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns CurrencyUnit.USD

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Failure::class.java)
        val reason = (result as FieldParseResult.Failure).reason
        assertThat(reason).contains("Failed to parse money amount")
    }

    @Test
    fun `parseFieldChange uses different currencies correctly`() {
        val priceId = Id.of<DbCatalogProductOptionPrice>(456)
        val entry = createEntry(
            entityIdentifier = priceId.toString(),
            beforeValue = 5000L,
            afterValue = 6000L,
        )

        every {
            ProductOptionPriceCurrencyQueries.getCurrencyById(any(), priceId)
        } returns CurrencyUnit.JPY

        val result = parser.parseFieldChange(entry)

        assertThat(result).isInstanceOf(FieldParseResult.Success::class.java)
        val fieldChange = (result as FieldParseResult.Success).fieldChange
        assertThat(fieldChange.priceChange!!.oldValue?.currency).isEqualTo("JPY")
        assertThat(fieldChange.priceChange!!.newValue?.currency).isEqualTo("JPY")
    }

    private fun createEntry(
        entityIdentifier: String,
        beforeValue: Any?,
        afterValue: Any?,
    ): ProductChangeHistoryEntryData {
        return ProductChangeHistoryEntryData(
            versionId = "test-version-id",
            fieldName = "wholesalePrice",
            fieldType = WHOLESALE_PRICE,
            entityIdentifier = entityIdentifier,
            beforeValue = beforeValue?.let { gson.toJson(it) },
            afterValue = afterValue?.let { gson.toJson(it) },
            changeOperation = ChangeOperation.MODIFIED,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productOptionName = "Size M",
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
            changeUserToken = null,
            changeApiPartnerToken = null,
            changedAt = DateTime(2024, 1, 1, 0, 0),
            inventoryLocation = null,
        )
    }
}
