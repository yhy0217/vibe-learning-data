package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ChangedRowsDetector
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.TaxonomyType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val HERO_URL = "https://cdn.faire.com/hero.png"
private const val SECONDARY_URL = "https://cdn.faire.com/secondary.png"
private const val ENGRAVING_NAME = "Engraving"
private const val COLOR_NAME = "Color"
private const val MONOGRAM_NAME = "Monogram"
private const val THREAD_COLOR_NAME = "Thread color"
private const val VIEWER_CURRENCY_CHARGE_CENTS = 500L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ChangedRowsDetectorTest {
    private val transactor: Transactor = mockk()
    private val inventoryQuantityReader: InventoryQuantityReader = mockk()

    private val changedRowsDetector = ChangedRowsDetector(
        transactor = transactor,
        inventoryQuantityReader = inventoryQuantityReader,
    )

    private val firstCustomization = activeCustomization(fieldName = ENGRAVING_NAME)
    private val secondCustomization = activeCustomization(fieldName = COLOR_NAME)

    private val testProduct = Product(
        token = Token.generate<PRODUCT>().id,
        name = "Test Product",
        description = "Test Description",
        taxonomyType = TaxonomyType(name = "Test Category"),
        lifecycleState = Product.LifecycleState.PUBLISHED,
        unitMultiplier = 1L,
        minOrderQuantity = 1L,
        perStyleMinOrderQuantity = 0L,
        preorderable = false,
        customizations = listOf(ProductCustomization(active = false)),
        makerBestSeller = false,
        allowSalesWhenOutOfStock = false,
        options = listOf(
            ProductOption(
                token = Token.generate<PRODUCT_OPTION>().id,
                brandCode = "SKU_S",
                variations = listOf(ProductVariation(name = "Size", value_ = "S")),
            ),
            ProductOption(
                token = Token.generate<PRODUCT_OPTION>().id,
                brandCode = "SKU_M",
                variations = listOf(ProductVariation(name = "Size", value_ = "M")),
            ),
        ),
    )

    @BeforeEach
    fun setUp() {
        val readSession: ReadSession = mockk()
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            firstArg<KReadOnlySessionCall<Any>>().invoke(readSession)
        }
        every { inventoryQuantityReader.getQuantitiesInSession(readSession, any(), any()) } returns mapOf()
    }

    @Test
    fun `detect returns empty set when product and options are truly unchanged`() {
        val parseResult = createIdenticalParseResult(testProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when product attributes are modified`() {
        val parseResult = createIdenticalParseResult(testProduct).copy(
            productAttributesModified = true,
        )

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect ignores a custom lead time change because it is written and reported separately`() {
        val parseResult = createIdenticalParseResult(testProduct).copy(
            customLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
            existingCustomLeadTimeRange = null,
        )

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when product name changes`() {
        val newProduct = testProduct.copy(name = "New Product Name")
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect ignores product description change when new description is null`() {
        val newProduct = testProduct.copy(description = null)
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when product description changes to non-null value`() {
        val newProduct = testProduct.copy(description = "New description")
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when taxonomy type changes`() {
        val newTaxonomyType = TaxonomyType(name = "New Category")
        val newProduct = testProduct.copy(taxonomyType = newTaxonomyType)
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when lifecycle state changes`() {
        val newProduct = testProduct.copy(lifecycleState = Product.LifecycleState.DRAFT)
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns specific row when only one option changes`() {
        val modifiedOption = testProduct.options[0].copy(brandCode = "NEW_SKU")
        val newProduct = testProduct.copy(
            options = listOf(modifiedOption, testProduct.options[1]),
        )
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactly(0)
    }

    @Test
    fun `detect returns row when inventory changes`() {
        val firstOptionKey = testProduct.options[0].key()
        val parseResult = createIdenticalParseResult(testProduct).copy(
            inventoryMapping = mapOf(firstOptionKey to InventoryQuantity.Quantity(50L)),
        )

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactly(0)
    }

    @Test
    fun `detect ignores inventory when it matches original`() {
        val parseResult = createIdenticalParseResult(testProduct).copy(
            inventoryMapping = mapOf(),
        )

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns row when new option is added`() {
        val newOption = ProductOption(
            token = Token.generate<PRODUCT_OPTION>().id,
            brandCode = "SKU_L",
            variations = listOf(ProductVariation(name = "Size", value_ = "L")),
        )
        val newProduct = testProduct.copy(
            options = testProduct.options + newOption,
        )

        val originalMapping = createIdenticalParseResult(testProduct).productOptionMapping
        val newMapping = originalMapping + (newOption.key() to 2)

        val parseResult = createIdenticalParseResult(testProduct).copy(
            product = newProduct,
            productOptionMapping = newMapping,
        )

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactly(2)
    }

    @Test
    fun `detect handles blank field clearing behavior`() {
        val clearedOption = testProduct.options[0].copy(
            brandCode = null,
        )
        val newProduct = testProduct.copy(
            description = "",
            options = listOf(clearedOption, testProduct.options[1]),
        )
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect does not crash when both products have empty options lists`() {
        val productWithNoOptions = testProduct.copy(options = listOf())

        val parseResult = createIdenticalParseResult(productWithNoOptions)

        val changedRows = changedRowsDetector.detect(productWithNoOptions, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when options list changes from empty to populated`() {
        val productWithNoOptions = testProduct.copy(options = listOf())

        val newOption = ProductOption(
            brandCode = "SKU_NEW",
            variations = listOf(ProductVariation(name = "Size", value_ = "S")),
        )
        val productWithOptions = productWithNoOptions.copy(options = listOf(newOption))

        val parseResult = ProductOrOptionDataParser.ParseResult(
            product = productWithOptions,
            productAttributesModified = false,
            productOptionMapping = mapOf(newOption.key() to 0),
            prepackMapping = mapOf(),
            inventoryMapping = mapOf(),
            prepacks = listOf(),
            reducedTaxRate = null,
            warnings = listOf(),
            customLeadTimeRange = null,
            existingCustomLeadTimeRange = null,
        )

        val changedRows = changedRowsDetector.detect(productWithNoOptions, parseResult)

        assertThat(changedRows).containsExactly(0)
    }

    @Test
    fun `detect returns all rows when options list changes from populated to empty`() {
        val productWithOptions = testProduct
        val productWithNoOptions = productWithOptions.copy(options = listOf())

        val parseResult = ProductOrOptionDataParser.ParseResult(
            product = productWithNoOptions,
            productAttributesModified = false,
            productOptionMapping = mapOf(),
            prepackMapping = mapOf(),
            inventoryMapping = mapOf(),
            prepacks = listOf(),
            reducedTaxRate = null,
            warnings = listOf(),
            customLeadTimeRange = null,
            existingCustomLeadTimeRange = null,
        )

        val changedRows = changedRowsDetector.detect(productWithOptions, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when unit multiplier changes`() {
        val newProduct = testProduct.copy(unitMultiplier = 6L)
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when min order quantity changes`() {
        val newProduct = testProduct.copy(minOrderQuantity = 10L)
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when per style min order quantity changes`() {
        val newProduct = testProduct.copy(perStyleMinOrderQuantity = 6L)
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect ignores null unit multiplier min order quantity and per style moq`() {
        val newProduct = testProduct.copy(
            unitMultiplier = null,
            minOrderQuantity = null,
            perStyleMinOrderQuantity = null,
        )
        val parseResult = createIdenticalParseResult(testProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(testProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when original product has duplicate hero images with unchanged urls`() {
        val originalProduct = testProduct.copy(
            images = listOf(
                Image(url = HERO_URL, type = Image.Type.HERO, sequence = 0L),
                Image(url = SECONDARY_URL, type = Image.Type.HERO, sequence = 1L),
            ),
        )
        val newProduct = originalProduct.copy(
            images = listOf(
                Image(url = HERO_URL, type = Image.Type.HERO, sequence = 0L),
                Image(url = SECONDARY_URL, type = Image.Type.PRODUCT, sequence = 1L),
            ),
        )
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect ignores image type differences when original product has no hero image`() {
        val originalProduct = testProduct.copy(
            images = listOf(
                Image(url = HERO_URL, type = null, sequence = 0L),
                Image(url = SECONDARY_URL, type = null, sequence = 1L),
            ),
        )
        val newProduct = originalProduct.copy(
            images = listOf(
                Image(url = HERO_URL, type = Image.Type.HERO, sequence = 0L),
                Image(url = SECONDARY_URL, type = Image.Type.PRODUCT, sequence = 1L),
            ),
        )
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect ignores inactive customizations that the sheet does not send back`() {
        val inactiveCustomization = activeCustomization(fieldName = MONOGRAM_NAME).copy(active = false)
        val keptCustomization = activeCustomization(fieldName = ENGRAVING_NAME)
        val originalProduct = testProduct.copy(customizations = listOf(inactiveCustomization, keptCustomization))
        val newProduct = originalProduct.copy(customizations = listOf(keptCustomization))
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect ignores active customizations that the legacy path leaves untouched`() {
        val originalProduct = testProduct.copy(customizations = listOf(firstCustomization, secondCustomization))
        val newProduct = originalProduct.copy(customizations = listOf(firstCustomization))
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult)

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when a later active customization changes`() {
        val originalProduct = testProduct.copy(customizations = listOf(firstCustomization, secondCustomization))
        val newProduct = originalProduct.copy(
            customizations = listOf(firstCustomization, secondCustomization.copy(fieldName = THREAD_COLOR_NAME)),
        )
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when an active customization is deactivated`() {
        val originalProduct = testProduct.copy(customizations = listOf(firstCustomization, secondCustomization))
        val newProduct = originalProduct.copy(
            customizations = listOf(firstCustomization, secondCustomization.copy(active = false)),
        )
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        val changedRows = changedRowsDetector.detect(originalProduct, parseResult)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect ignores V2 customizations that round trip unchanged`() {
        val originalProduct = productWithV2Customizations(firstCustomization, secondCustomization)

        val changedRows = detectWrittenV2(originalProduct, writtenV2(firstCustomization, secondCustomization))

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect compares V2 customizations against converted legacy customizations when the product has no V2`() {
        val originalProduct = testProduct.copy(customizations = listOf(firstCustomization, secondCustomization))

        val changedRows = detectWrittenV2(originalProduct, writtenV2(firstCustomization, secondCustomization))

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect ignores V2 fields that are explicitly sent back as inactive when they were already inactive`() {
        val inactiveCustomization = activeCustomization(fieldName = MONOGRAM_NAME).copy(active = false)
        val originalProduct = productWithV2Customizations(inactiveCustomization, firstCustomization)

        val changedRows = detectWrittenV2(originalProduct, writtenV2(firstCustomization, inactiveCustomization))

        assertThat(changedRows).isEmpty()
    }

    @Test
    fun `detect returns all rows when a V2 product level value changes`() {
        val originalProduct = productWithV2Customizations(firstCustomization, secondCustomization)
        val writtenV2 = writtenV2(firstCustomization, secondCustomization).copy(required = true)

        val changedRows = detectWrittenV2(originalProduct, writtenV2)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when a V2 field is renamed`() {
        val originalProduct = productWithV2Customizations(firstCustomization, secondCustomization)
        val writtenV2 = writtenV2(firstCustomization, secondCustomization.copy(fieldName = THREAD_COLOR_NAME))

        val changedRows = detectWrittenV2(originalProduct, writtenV2)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when a V2 field is deactivated`() {
        val originalProduct = productWithV2Customizations(firstCustomization, secondCustomization)
        val writtenV2 = writtenV2(firstCustomization, secondCustomization.copy(active = false))

        val changedRows = detectWrittenV2(originalProduct, writtenV2)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when a V2 field is added`() {
        val originalProduct = productWithV2Customizations(firstCustomization)
        val writtenV2 = writtenV2(firstCustomization, activeCustomization(fieldName = COLOR_NAME).copy(token = null))

        val changedRows = detectWrittenV2(originalProduct, writtenV2)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect returns all rows when a V2 product level value changes while every field is inactive`() {
        val inactiveCustomization = activeCustomization(fieldName = MONOGRAM_NAME).copy(active = false)
        val originalProduct = productWithV2Customizations(inactiveCustomization)
        val writtenV2 = writtenV2(inactiveCustomization).copy(required = true)

        val changedRows = detectWrittenV2(originalProduct, writtenV2)

        assertThat(changedRows).containsExactlyInAnyOrder(0, 1)
    }

    @Test
    fun `detect ignores an inactive V2 customization that round trips unchanged`() {
        val inactiveCustomization = activeCustomization(fieldName = MONOGRAM_NAME).copy(active = false)
        val originalProduct = productWithV2Customizations(inactiveCustomization)

        val changedRows = detectWrittenV2(originalProduct, writtenV2(inactiveCustomization))

        assertThat(changedRows).isEmpty()
    }

    private fun detectWrittenV2(originalProduct: Product, writtenV2: ProductCustomizationsV2): Set<Int> {
        val newProduct = originalProduct.copy(customizations = listOf(), customizationsV2 = writtenV2)
        val parseResult = createIdenticalParseResult(originalProduct).copy(product = newProduct)

        return changedRowsDetector.detect(originalProduct, parseResult)
    }

    private fun productWithV2Customizations(vararg customizations: ProductCustomization): Product {
        val stored = customizations.toList()
        return testProduct.copy(
            customizations = stored,
            customizationsV2 = ProductCustomizationsV2Converter.toV2(stored)!!.copy(
                brandToken = Token.generate<BRAND>().id,
                additionalCharge = FaireMoney(amountCents = VIEWER_CURRENCY_CHARGE_CENTS, currency = "USD"),
            ),
        )
    }

    private fun writtenV2(vararg customizations: ProductCustomization): ProductCustomizationsV2 =
        ProductCustomizationsV2Converter.toV2(customizations.toList())!!

    private fun activeCustomization(fieldName: String): ProductCustomization = ProductCustomization(
        token = Token.generate<PRODUCT_CUSTOMIZATION>().id,
        active = true,
        fieldName = fieldName,
    )

    private fun createIdenticalParseResult(originalProduct: Product): ProductOrOptionDataParser.ParseResult {
        val optionMapping = originalProduct.options.mapIndexed { index, option ->
            option.key() to index
        }.toMap()

        return ProductOrOptionDataParser.ParseResult(
            product = originalProduct,
            productAttributesModified = false,
            productOptionMapping = optionMapping,
            prepackMapping = mapOf(),
            inventoryMapping = mapOf(),
            prepacks = listOf(),
            reducedTaxRate = null,
            warnings = listOf(),
            customLeadTimeRange = null,
            existingCustomLeadTimeRange = null,
        )
    }
}
