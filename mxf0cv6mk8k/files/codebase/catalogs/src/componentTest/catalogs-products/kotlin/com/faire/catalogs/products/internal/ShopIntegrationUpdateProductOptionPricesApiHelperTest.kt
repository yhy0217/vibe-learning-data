package com.faire.catalogs.products.internal

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.DataUpdateStrategy
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.internal.endpoint.ShopIntegrationUpdateProductOptionPricesApiHelper
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.EntryName
import com.faire.product.ProductBuilder
import com.faire.product.ProductPriceSettings
import com.faire.product.blueOption
import com.faire.product.greenOption
import com.faire.product.internal.blueOption
import com.faire.product.internal.greenOption
import com.faire.product.internal.pinkOption
import com.faire.product.internal.redOption
import com.faire.product.redOption
import com.faire.product.toInternal
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val UNKNOWN_CURRENCY_CODE = "GBR"

private object ShopIntegrationUpdateProductOptionPricesApiHelperTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopIntegrationUpdateProductOptionPricesApiHelperTest {
    @MiskTestModule
    private val module = ShopIntegrationUpdateProductOptionPricesApiHelperTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var shopIntegrationUpdateProductOptionPricesApiHelper: ShopIntegrationUpdateProductOptionPricesApiHelper

    @Inject
    private lateinit var productWriteService: ProductWriteService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `update prices endpoint has manual logging`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val productOptionToken = product.options.single().token!!

        val optionPrices = mapOf(
            productOptionToken to InternalProductOptionPricesUpdate(
                prices = constructSingleInternalPrice(
                    wholesalePriceCents = 5_00L,
                    retailPriceCents = 10_00L,
                    currency = "USD",
                ),
            ),
        )

        TestInfoAppender.takeEntries()

        updateProductPrices(productToken, optionPrices)
            .options
            .single { it.token == productOptionToken }

        val messagesWithProductToken = TestInfoAppender.takeEntries().filter { it.message.contains(productToken.id) }
        assertThat(messagesWithProductToken).isNotEmpty()
        assertThat(messagesWithProductToken)
            .anySatisfy { logData ->
                assertThat(logData.message)
                    .contains(
                        "Updating prices for $productToken with request:",
                        *optionPrices.keys.toTypedArray(),
                    )
            }
    }

    @Test
    fun `can add and update prices`() {
        val product = productBuilderProvider.get().build(brand)
        // product only has 1 price
        val optionPrice = product.options.single().prices.single()
        val optionToken = product.options.single().token!!
        assertThat(optionPrice.geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
        val usdPrice = optionPrice.toInternal()

        // add a CAD price
        val cadPrices =
            constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "CAD")
        val cadPricesMap = mapOf(optionToken to InternalProductOptionPricesUpdate(prices = cadPrices))
        with(updateProductPrices(product.token!!.toToken(), cadPricesMap)) {
            val updatedPrices = options.single().prices
            assertThat(updatedPrices).hasSize(2)
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "CAD" }).isEqualTo(cadPrices.single())
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "USD" }).isEqualTo(usdPrice)
        }

        // Update the CAD price to be bigger
        val cadPrices2 =
            constructSingleInternalPrice(wholesalePriceCents = 50L, retailPriceCents = 100L, currency = "CAD")
        val cadPricesMap2 = mapOf(optionToken to InternalProductOptionPricesUpdate(prices = cadPrices2))
        with(updateProductPrices(product.token!!.toToken(), cadPricesMap2)) {
            val updatedPrices = options.single().prices
            assertThat(updatedPrices).hasSize(2)
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "CAD" }).isEqualTo(cadPrices2.single())
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "USD" }).isEqualTo(usdPrice)
        }

        // Confirm no price update results in no change
        with(updateProductPrices(product.token!!.toToken(), optionPrices = mapOf())) {
            val updatedPrices = options.single().prices
            assertThat(updatedPrices).hasSize(2)
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "CAD" }).isEqualTo(cadPrices2.single())
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "USD" }).isEqualTo(usdPrice)
        }
    }

    @Test
    fun `can update prices for draft preorder product with no orderability fields set`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .setPreorderable(true)
            .addProductOption(listOf(ProductVariation("size", "S")), "S_SKU")
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!

        // add a CAD price
        val cadPrices =
            constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "CAD")
        val cadPricesMap = mapOf(optionToken to InternalProductOptionPricesUpdate(prices = cadPrices))
        with(updateProductPrices(productToken, cadPricesMap)) {
            val updatedPrices = options.single().prices
            assertThat(updatedPrices).hasSize(2)
            assertThat(updatedPrices.single { it.wholesalePrice!!.currency == "CAD" }).isEqualTo(cadPrices.single())
        }
    }

    @Test
    fun `can add and update prices for all valid options`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("color", "red"),
                    ProductVariation("color", "green"),
                    ProductVariation("color", "blue"),
                    ProductVariation("color", "pink"),
                ),
            )
            .build(brand)

        // product options only have 1 price
        assertThat(product.options).allMatch { it.prices.single().geoConstraint == USA_GEOCONSTRAINT }
        // all the prices should be the same
        val usdPrice = product.options.flatMap { it.prices }.distinct().single()
        val internalUsdPrice = usdPrice.toInternal()

        val productToken = product.token!!.toToken<PRODUCT>()

        // delete the blue option, driven through the same production write path the brand-facing
        // update-product action uses, rather than fabricating the row directly.
        deleteOption(product, product.blueOption().token!!)

        // assert the blue option state & price
        with(updateProductPrices(productToken, mapOf())) {
            assertThat(blueOption().lifecycleState).isEqualTo(SOFT_DELETED)
            assertThat(blueOption().prices).isEmpty()
        }

        val cadPrices =
            constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "CAD")
        val cadPrice = cadPrices.single()
        val cadPricesMap = mapOf(
            // a real token
            product.redOption().token!! to InternalProductOptionPricesUpdate(prices = cadPrices),
            // an upper case token
            product.greenOption().token!!.uppercase() to InternalProductOptionPricesUpdate(
                prices = cadPrices,
            ),
            // a token for a deleted option
            product.blueOption().token!! to InternalProductOptionPricesUpdate(prices = cadPrices),
            // a fake token
            "po_validfaketoken" to InternalProductOptionPricesUpdate(prices = cadPrices),
        ).mapKeys { it.key }

        with(updateProductPrices(productToken, cadPricesMap)) {
            // no exceptions

            // red and green updated
            assertThat(redOption().prices)
                .containsExactlyInAnyOrder(cadPrice, internalUsdPrice)
            assertThat(greenOption().prices)
                .containsExactlyInAnyOrder(cadPrice, internalUsdPrice)

            // blue option was deleted and unmodified
            assertThat(blueOption().lifecycleState).isEqualTo(SOFT_DELETED)
            assertThat(blueOption().prices).isEmpty()

            // pink option unmodified
            assertThat(pinkOption().prices).containsExactly(internalUsdPrice)
        }
    }

    @Test
    fun `cannot add prices in invalid or unsupported currencies`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        // product only has 1 price
        val option = product.options.single()
        val optionPrice = option.prices.single()
        val optionToken = option.token!!

        assertThat(optionPrice.geoConstraint).isEqualTo(USA_GEOCONSTRAINT)
        val usdPrice = optionPrice.toInternal()

        // add a fake XXX price
        val xxxPrices =
            constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "XXX")
        val xxxPricesMap = mapOf(optionToken to InternalProductOptionPricesUpdate(prices = xxxPrices))
        with(updateProductPrices(productToken, xxxPricesMap)) {
            assertThat(options.single().prices).containsExactly(usdPrice)
        }

        // add a JPY (Japanese Yen) price
        val jpyPrices =
            constructSingleInternalPrice(wholesalePriceCents = 10L, retailPriceCents = 20L, currency = "JPY")
        val jpyPricesMap = mapOf(optionToken to InternalProductOptionPricesUpdate(prices = jpyPrices))
        with(updateProductPrices(productToken, jpyPricesMap)) {
            assertThat(options.single().prices).containsExactly(usdPrice)
        }
    }

    @Test
    fun `unknown wholesale currency rejects the whole price update`() {
        assertUnknownCurrencyRejectsWholeUpdate(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(amountCents = 10L, currency = UNKNOWN_CURRENCY_CODE),
                retailPrice = FaireMoney(amountCents = 20L, currency = "USD"),
            ),
        )
    }

    @Test
    fun `unknown retail currency rejects the whole price update`() {
        assertUnknownCurrencyRejectsWholeUpdate(
            InternalProductOption.Price(
                wholesalePrice = FaireMoney(amountCents = 10L, currency = "USD"),
                retailPrice = FaireMoney(amountCents = 20L, currency = UNKNOWN_CURRENCY_CODE),
            ),
        )
    }

    @Test
    fun `unknown retail currency without wholesale price rejects the whole price update`() {
        assertUnknownCurrencyRejectsWholeUpdate(
            InternalProductOption.Price(
                retailPrice = FaireMoney(amountCents = 20L, currency = UNKNOWN_CURRENCY_CODE),
            ),
        )
    }

    private fun assertUnknownCurrencyRejectsWholeUpdate(unknownCurrencyPrice: InternalProductOption.Price) {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation(name = "color", value_ = "red"),
                    ProductVariation(name = "color", value_ = "blue"),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val originalPrices = product.options.associate { option ->
            option.token!! to option.prices.map { it.toInternal() }
        }
        val validPrices = constructSingleInternalPrice(
            wholesalePriceCents = 10L,
            retailPriceCents = 20L,
            currency = "CAD",
        )
        val priceUpdates = mapOf(
            product.redOption().token!! to InternalProductOptionPricesUpdate(prices = validPrices),
            product.blueOption().token!! to InternalProductOptionPricesUpdate(
                prices = validPrices + unknownCurrencyPrice,
            ),
        )

        assertThatThrownBy {
            updateProductPrices(productToken, priceUpdates)
        }.isBadRequest("Invalid currency code in product option prices")

        val persistedPrices = updateProductPrices(productToken, mapOf()).options.associate { option ->
            option.token!! to option.prices
        }
        assertThat(persistedPrices).isEqualTo(originalPrices)
    }

    @Test
    fun `update product prices ignores invalid and zero prices`() {
        val product = productBuilderProvider.get().build(brand)
        val optionPrice = product.options.single().prices.single()
        assertThat(optionPrice.geoConstraint).isEqualTo(USA_GEOCONSTRAINT)

        val usdPrice = optionPrice.toInternal()
        val optionToken = product.options.single().token!!

        val priceWithZeroWholesaleAmount = constructSingleInternalPrice(
            wholesalePriceCents = 0L,
            retailPriceCents = 10_00L,
            currency = "CAD",
        )
        with(updateProductOptionPrices(product.token!!, optionToken, priceWithZeroWholesaleAmount)) {
            assertThat(prices).containsExactly(usdPrice)
        }

        val priceWithZeroRetailAmount = constructSingleInternalPrice(
            wholesalePriceCents = 10_00L,
            retailPriceCents = 0L,
            currency = "CAD",
        )
        with(updateProductOptionPrices(product.token!!, optionToken, priceWithZeroRetailAmount)) {
            assertThat(prices).containsExactly(usdPrice)
        }

        val priceWithoutCurrency = InternalProductOption.Price(
            wholesalePrice = FaireMoney(10_00L, null),
            retailPrice = FaireMoney(15_00L, null),
        )
        with(updateProductOptionPrices(product.token!!, optionToken, listOf(priceWithoutCurrency))) {
            assertThat(prices).containsExactly(usdPrice)
        }

        settingsMutator.writeSingleValue(ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO, 2.0)

        val priceBelowMinRatio = constructSingleInternalPrice(
            wholesalePriceCents = 10_00L,
            retailPriceCents = 11_00L,
            currency = "CAD",
        )
        with(updateProductOptionPrices(product.token!!, optionToken, priceBelowMinRatio)) {
            assertThat(prices).containsExactly(usdPrice)
        }
    }

    @Test
    fun `price update will not fail on tariff code validation`() {
        val product = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Size", "S")),
                ),
                ProductOption(
                    variations = listOf(ProductVariation("Size", "M")),
                ),
            )
            .build(brand)
        val productToken = product.token!!

        transactor.callPrimary { session ->
            val dbProductOptions = ProductQueries.findByToken(session, productToken).getNonDeletedOptions()
            for (dbProductOption in dbProductOptions) {
                dbProductOption.tariffCode = "BAD"
            }
        }

        val newPrices = constructSingleInternalPrice(
            wholesalePriceCents = 5_00L,
            retailPriceCents = 10_00L,
            currency = "USD",
        )

        val optionToken1 = product.options[0].token!!
        with(updateProductOptionPrices(product.token!!, optionToken1, newPrices)) {
            assertThat(prices).containsExactly(newPrices.single())
        }

        // Tariff codes were not changed
        transactor.callPrimaryReadOnly { session ->
            val dbProductOptions = ProductQueries.findByToken(session, productToken).getNonDeletedOptions()
            assertThat(dbProductOptions.map { it.tariffCode }).containsOnly("BAD")
        }
    }

    @Test
    fun `price update not including all options will not fail on product variation map localized name mismatch`() {
        val germanBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.GERMAN)

        val product = productBuilderProvider.get()
            .setLocaleKey(LocaleKey.GERMAN)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Farbe", "Rot")),
                ),
                ProductOption(
                    variations = listOf(ProductVariation("Farbe", "Blau")),
                ),
            )
            .build(germanBrand)

        // Set English translated text
        transactor.callPrimary { session ->
            val dbLocalizedVariationMapEntry = singleDbVariationMapEntry(session, product.token!!, "Farbe")
            val dbEnglishTranslation = dbLocalizedVariationMapEntry.localizedData
                .single { it.localeKey == ENGLISH }
                .nameTranslation
            dbEnglishTranslation.setText(session, "Color")
        }

        val newPrices = constructSingleInternalPrice(
            wholesalePriceCents = 5_00L,
            retailPriceCents = 10_00L,
            currency = "EUR",
        )
        val optionToken = product.options.first().token!!

        with(updateProductOptionPrices(product.token!!, optionToken, newPrices)) {
            assertThat(prices).contains(newPrices.single())
        }
    }

    @Test
    fun `price update will not fail on product variation map localized name mismatch`() {
        val germanBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.GERMAN)

        val product = productBuilderProvider.get()
            .setLocaleKey(LocaleKey.GERMAN)
            .withVariations(listOf(ProductVariation("color", "red")))
            .build(germanBrand)

        // Set English translated text to differ slightly from original locale text
        transactor.callPrimary { session ->
            val dbColorEntry = singleDbVariationMapEntry(session, product.token!!, "color")
            val dbEntryLocalizedData = dbColorEntry
                .localizedData
                .single { it.localeKey == ENGLISH }

            dbEntryLocalizedData.nameTranslation.setText(session, "Color")
        }

        val optionToken = product.options.single().token!!

        val newPrices = constructSingleInternalPrice(
            wholesalePriceCents = 5_00L,
            retailPriceCents = 10_00L,
            currency = "EUR",
        )

        with(updateProductOptionPrices(product.token!!, optionToken, newPrices)) {
            assertThat(prices).contains(newPrices.single())
        }
    }

    // See: https://github.com/Faire/backend/pull/149538/files
    @Test
    fun `price update will not update original locale strings to english translated strings`() {
        val germanBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.GERMAN)

        val product = productBuilderProvider.get()
            .setLocaleKey(LocaleKey.GERMAN)
            .setName("Brot")
            .build(germanBrand)

        // Set English translated string
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken())
            val dbEnglishLocalizedData = dbProduct.localizedData.single { it.localeKey == ENGLISH }

            val dbEnglishTranslation = dbEnglishLocalizedData.nameTranslation
            dbEnglishTranslation.setText(session, "Bread")
            session.save(dbEnglishTranslation)
        }

        val optionToken = product.options.single().token!!
        val newPrices = constructSingleInternalPrice(
            wholesalePriceCents = 5_00L,
            retailPriceCents = 10_00L,
            currency = "EUR",
        )
        updateProductOptionPrices(product.token!!, optionToken, newPrices)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!.toToken())
            assertThat(dbProduct.getUntranslatedName()).isEqualTo("Brot")
        }
    }

    // MAR2-248: the price path used to read the whole product and write all of it back, unmasked. `shortDescription`
    // makes that visible in a single transaction: the read derives it from `description` when the column is null, so
    // an unmasked write persists the derived value.
    @Test
    fun `price update does not write back product content it only read`() {
        val product = productBuilderProvider.get()
            .setDescription("A very cozy hand knit sweater")
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        assertThat(dbShortDescription(productToken)).isNull()

        val newPrices = constructSingleInternalPrice(
            wholesalePriceCents = 5_00L,
            retailPriceCents = 10_00L,
            currency = "USD",
        )
        with(updateProductOptionPrices(product.token!!, product.options.single().token!!, newPrices)) {
            assertThat(prices).contains(newPrices.single())
        }

        assertThat(dbShortDescription(productToken)).isNull()
    }

    private fun deleteOption(product: Product, optionToken: String) {
        val productUpdate = product.withoutLegacyStateFields().toBrandProductUpdate()
        productWriteService.updateProduct(
            productUpdate.copy(
                options = listOf(
                    productUpdate.options.single { it.token == optionToken }.copy(
                        state = Product.State.DELETED,
                        lifecycleState = SOFT_DELETED,
                    ),
                ),
            ),
            pricesStrategy = DataUpdateStrategy.REPLACE,
        )
    }

    private fun updateProductPrices(
        productToken: Token<PRODUCT>,
        optionPrices: Map<String, InternalProductOptionPricesUpdate>,
    ): InternalProduct {
        return shopIntegrationUpdateProductOptionPricesApiHelper.updateProductPrices(
            InternalUpdateProductOptionPricesRequest(
                productToken = productToken.id,
                optionPrices = optionPrices,
            ),
        ).product!!
    }

    private fun updateProductOptionPrices(
        productToken: String,
        optionToken: String,
        prices: List<InternalProductOption.Price>,
    ): InternalProductOption {
        val optionPrices = mapOf(optionToken to InternalProductOptionPricesUpdate(prices = prices))

        return updateProductPrices(productToken.toToken(), optionPrices)
            .options
            .firstOrNull { it.token == optionToken }!!
    }

    private fun dbShortDescription(productToken: Token<PRODUCT>): String? {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).shortDescription
        }
    }

    private fun constructSingleInternalPrice(
        wholesalePriceCents: Long,
        retailPriceCents: Long,
        currency: String,
    ): List<InternalProductOption.Price> {
        return listOf(
            InternalProductOption.Price(
                wholesalePrice = moneyOf(wholesalePriceCents, currencyCode = currency),
                retailPrice = moneyOf(retailPriceCents, currencyCode = currency),
            ),
        )
    }

    private fun singleDbVariationMapEntry(
        session: ReadSession,
        productToken: String,
        entryName: String,
    ): DbCatalogProductVariationMapEntry {
        return session.createYawnCriteria(DbCatalogProductVariationMapEntryTable) { entry ->
            addEq(entry.productToken, productToken.toToken<PRODUCT>())
            addEq(entry.name, EntryName(entryName))
        }.uniqueResult()!!
    }
}
