package com.faire.shop_integration.converters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.LogLevel
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.product.PriceRegion
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionPrice
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private const val MISSING_CURRENCY_WARNING = "Currency to percentages map does not contain key MXN"

private val RETAIL_SOT = PriceConversionSetting(retailPricePercentage = 100, wholesalePricePercentage = 50)
private val WHOLESALE_SOT = PriceConversionSetting(retailPricePercentage = 200, wholesalePricePercentage = 100)

/**
 * Golden cases for [ShopifyToFaireProductPriceConverter], the arithmetic the price pusher and the admin diagnostics
 * dry run share. Prices are (currency, retail, wholesale) in minor units.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class ShopifyToFaireProductPriceConverterGoldenTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var converter: ShopifyToFaireProductPriceConverter

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()

        brandToken = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            posLinkId = dbPosLink.id
        }
        seedShopCurrency("USD")
    }

    @Test
    fun `retail source of truth converts each supported currency and drops the rest`() {
        assertThat(convert(seedOption("USD" to 4_000))).containsExactly(price("USD", 4_000, 2_000))
        assertThat(convert(seedOption("USD" to 4_500))).containsExactly(price("USD", 4_500, 2_250))
        assertThat(convert(seedOption("CAD" to 5_200))).containsExactly(price("CAD", 5_200, 2_600))
        assertThat(convert(seedOption("USD" to 4_000, "CAD" to 5_200, "JPY" to 90_000)))
            .containsExactlyInAnyOrder(price("USD", 4_000, 2_000), price("CAD", 5_200, 2_600))
        assertThat(convert(seedOption("JPY" to 90_000))).isEmpty()
    }

    @Test
    fun `the legacy price is used only on a USD shop with no price rows`() {
        assertThat(convert(seedOption(legacyPrice = 3_000))).containsExactly(price("USD", 3_000, 1_500))
        assertThat(convert(seedOption("USD" to 4_000, legacyPrice = 3_000))).containsExactly(price("USD", 4_000, 2_000))
    }

    @Test
    fun `the legacy price is ignored on a shop that isn't USD`() {
        seedShopCurrency("CAD")

        assertThat(convert(seedOption(legacyPrice = 3_000))).isEmpty()
    }

    @Test
    fun `wholesale source of truth, zero prices, rounding and the case divisor`() {
        assertThat(convert(seedOption("USD" to 4_000), WHOLESALE_SOT)).containsExactly(price("USD", 8_000, 4_000))
        assertThat(convert(seedOption("USD" to 1))).isEmpty()
        assertThat(convert(seedOption("USD" to 1_001), PriceConversionSetting(125, 100)))
            .containsExactly(price("USD", 1_252, 1_001))
        assertThat(convert(seedOption("USD" to 1_001), PriceConversionSetting(126, 100)))
            .containsExactly(price("USD", 1_261, 1_001))
        assertThat(convert(seedOption("USD" to 1_001), PriceConversionSetting(100, 10)))
            .containsExactly(price("USD", 1_001, 101))
        assertThat(convert(seedOption("USD" to 4_000), caseSizeDivisor = 12)).containsExactly(price("USD", 334, 167))
    }

    @Test
    fun `preserve margin keeps a Faire margin outside the tolerance and snaps back inside it`() {
        val option = seedOption("USD" to 4_000)

        assertThat(pushPreservingMargin(option, fairePrices = listOf())).containsExactly(price("USD", 4_000, 2_000))
        assertThat(pushPreservingMargin(option, listOf(fairePrice(retail = 0, wholesale = 0))))
            .containsExactly(price("USD", 4_000, 2_000))
        assertThat(pushPreservingMargin(option, listOf(fairePrice(retail = 10_000, wholesale = 5_020))))
            .containsExactly(price("USD", 4_000, 2_000))
        assertThat(pushPreservingMargin(option, listOf(fairePrice(retail = 5_000, wholesale = 3_500))))
            .containsExactly(price("USD", 4_000, 2_800))
        assertThat(
            pushPreservingMargin(
                option,
                listOf(fairePrice(retail = 5_000, wholesale = 3_500)),
                marginToPreserve = PriceConversionSetting(100, 70),
            ),
        ).containsExactly(price("USD", 4_000, 2_000))
    }

    @Test
    fun `SOT-only keeps the existing non-source-of-truth price while the ratio is in range`() {
        val option = seedOption("USD" to 4_000)

        assertThat(pushSotOnly(option, listOf(fairePrice(retail = 5_000, wholesale = 3_000))))
            .containsExactly(price("USD", 4_000, 3_000))
        assertThat(pushSotOnly(option, listOf(fairePrice(currency = "CAD", retail = 5_000, wholesale = 3_000)))).isEmpty()
        assertThat(pushSotOnly(option, listOf(fairePrice(retail = 5_000, wholesale = 3_500))))
            .containsExactly(price("USD", 4_000, 2_800))
        assertThat(pushSotOnly(option, listOf(fairePrice(retail = 5_000, wholesale = 300))))
            .containsExactly(price("USD", 4_000, 240))
        assertThat(pushSotOnly(option, listOf(fairePrice(retail = 5_000, wholesale = 3_000, deleted = true)))).isEmpty()
    }

    @Test
    fun `SOT-only with wholesale as the source of truth`() {
        val option = seedOption("USD" to 4_000)

        assertThat(pushSotOnly(option, listOf(fairePrice(retail = 4_500, wholesale = 2_000)), WHOLESALE_SOT))
            .containsExactly(price("USD", 9_000, 4_000))
        assertThat(pushSotOnly(option, listOf(fairePrice(retail = 50_000, wholesale = 2_000)), WHOLESALE_SOT))
            .containsExactly(price("USD", 100_000, 4_000))
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `a single currency percentages map converts only that currency without warning about other supported currencies`() {
        val option = seedOption("USD" to 4_000, "MXN" to 80_000)
        TestWarningAppender.reset()

        assertThat(convertOnlyUsd(option)).containsExactly(price("USD", 4_000, 2_000))
        assertThat(TestWarningAppender.takeMessages()).doesNotContain(MISSING_CURRENCY_WARNING)
    }

    private fun convertOnlyUsd(optionId: Id<DbPosProductOption>): List<Triple<String, Long?, Long?>> = inScope { session ->
        converter.convertPrices(
            session = session,
            currencyToPercentages = converter.getCurrencyToPercentagesMap(
                session = session,
                faireBrandToken = brandToken,
                dbFaireBrandProductOptionPrices = listOf(),
                priceConversionSetting = RETAIL_SOT,
                preserveMarginOnFaire = false,
            ).filterKeys { it == com.faire.proto.currency.CurrencyUnit.USD },
            dbPosProductOption = session.load(optionId),
            caseSizeDivisor = 1,
        )
    }

    private fun convert(
        optionId: Id<DbPosProductOption>,
        setting: PriceConversionSetting = RETAIL_SOT,
        caseSizeDivisor: Long = 1,
    ): List<Triple<String, Long?, Long?>> = inScope { session ->
        converter.convertPricesWithShopCurrenciesCoverageCheck(
            session = session,
            currencyToPercentages = converter.getCurrencyToPercentagesMap(
                session = session,
                faireBrandToken = brandToken,
                dbFaireBrandProductOptionPrices = listOf(),
                priceConversionSetting = setting,
                preserveMarginOnFaire = false,
            ),
            dbPosProductOption = session.load(optionId),
            caseSizeDivisor = caseSizeDivisor,
        )
    }

    private fun pushPreservingMargin(
        optionId: Id<DbPosProductOption>,
        fairePrices: List<FairePrice>,
        marginToPreserve: PriceConversionSetting? = null,
    ): List<Triple<String, Long?, Long?>> = inScope { session ->
        converter.toFairePriceUpdate(
            session = session,
            currencyToPercentages = converter.getCurrencyToPercentagesMap(
                session = session,
                faireBrandToken = brandToken,
                dbFaireBrandProductOptionPrices = createFairePrices(session, fairePrices),
                priceConversionSetting = RETAIL_SOT,
                preserveMarginOnFaire = true,
                marginToPreserveOnFaire = marginToPreserve,
            ),
            dbPosProductOption = session.load(optionId),
            caseSizeDivisor = 1,
        ).prices
    }

    private fun pushSotOnly(
        optionId: Id<DbPosProductOption>,
        fairePrices: List<FairePrice>,
        setting: PriceConversionSetting = RETAIL_SOT,
    ): List<Triple<String, Long?, Long?>> = inScope { session ->
        val dbFairePrices = createFairePrices(session, fairePrices)
        converter.toFairePriceUpdateSotOnly(
            session = session,
            currencyToPercentages = converter.getCurrencyToPercentagesMap(
                session = session,
                faireBrandToken = brandToken,
                dbFaireBrandProductOptionPrices = dbFairePrices,
                priceConversionSetting = setting,
                preserveMarginOnFaire = true,
            ),
            dbPosProductOption = session.load(optionId),
            dbFaireBrandProductOptionPrices = dbFairePrices,
            priceConversionSetting = setting,
            caseSizeDivisor = 1,
        ).prices
    }

    private fun inScope(
        block: (WriteSession) -> List<InternalProductOption.Price>,
    ): List<Triple<String, Long?, Long?>> = brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
        transactor.callPrimary { session -> block(session) }
    }.map { Triple(checkNotNull(it.retailPrice?.currency), it.retailPrice?.amountCents, it.wholesalePrice?.amountCents) }

    private fun price(currency: String, retail: Long, wholesale: Long) = Triple(currency, retail, wholesale)

    private fun fairePrice(
        currency: String = "USD",
        retail: Long,
        wholesale: Long,
        deleted: Boolean = false,
    ) = FairePrice(currency, retail, wholesale, deleted)

    private fun createFairePrices(session: WriteSession, prices: List<FairePrice>): List<DbFaireBrandProductOptionPrice> {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        return prices.map { price ->
            DbFaireBrandProductOptionPrice.create(
                session = session,
                sourceVersion = 1,
                productOptionToken = productOptionToken,
                priceRegion = PriceRegion.USA,
                currencyUnit = CurrencyUnit.of(price.currency),
                retailPriceCents = price.retail,
                wholesalePriceCents = price.wholesale,
                deleted = price.deleted,
            )
        }
    }

    private fun seedShopCurrency(currency: String) {
        transactor.callPrimary { session ->
            val dbLocation = PosLocationQueries.findAllByPosLinkId(session, posLinkId).singleOrNull()
                ?: DbPosLocation(posLinkId = posLinkId, externalId = "location", json = "{}")
            dbLocation.currency = currency
            session.save(dbLocation)
        }
    }

    private fun seedOption(vararg prices: Pair<String, Long>, legacyPrice: Long? = null): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, "product-${UUID.randomUUID()}")
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = "{}"
            session.save(dbPosProduct)

            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "option-${UUID.randomUUID()}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            dbPosProductOption.price_amount = legacyPrice
            session.save(dbPosProductOption)
            for ((currency, priceMinor) in prices) {
                val dbPrice = DbPosProductOptionPrice(dbPosLink.id, dbPosProductOption, currency, priceMinor)
                dbPosProductOption.prices.add(dbPrice)
                session.save(dbPrice)
            }
            dbPosProductOption.id
        }
    }
}

private data class FairePrice(
    val currency: String,
    val retail: Long,
    val wholesale: Long,
    val deleted: Boolean,
)
