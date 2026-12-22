package com.faire.shop_integration.faire.brand.sync.price

import com.faire.address.Country.DEU
import com.faire.address.Country.USA
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState.ABORTED
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.currency.CurrencyUnit.CAD
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.currency.CurrencyUnit.GBP
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.CountryGroup.EUROPE
import com.faire.proto.data.CountryGroup.NORTH_AMERICA
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice.Price
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_DEFAULT_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionTable
import com.faire.shop_integration.faire.brand.replaceVariantPresentmentPrices
import com.faire.test.RunJobs
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPriceSyncWithPreservedMarginTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var faireProductOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        // TODO(FD-234190): remove this once we can always run SKU matching before auto product creation
        // disable auto product creation because some tests on this class rely on the automatic SKU matching feature to
        // match products and options, however the automatic product creation also runs and creates new products before
        // they are matched which interferes with the tests.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )
        shopifyClient.addLocation("USA")

        val shopifyProductAndMatchedFaireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        faireProductOptionToken = shopifyProductAndMatchedFaireProduct.faireProducts.single()
            .options.single().token!!.toToken()
        shopifyProduct = shopifyProductAndMatchedFaireProduct.shopifyProducts.single()

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "12",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "8",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = CAD.name,
                        amount = "7",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `does not use Faire preserved margin when there is no Faire product option price for the product option`() {
        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "15",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(15_00L, USD.name),
                    wholesalePrice = FaireMoney(7_50L, USD.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(10_00L, EUR.name),
                    wholesalePrice = FaireMoney(5_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(7_00L, CAD.name),
                    wholesalePrice = FaireMoney(3_50L, CAD.name),
                ),
            ),
        )
    }

    @Test
    fun `does not use Faire preserved margin when Faire product option price doesn't have retail price`() {
        // USD WSP / RP = 1200 / 2300 = 0.5217.
        // This converts to a price conversion setting with
        // retail_price_percentage = 100 and wholesale_price_percentage = 52.17
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 23_00L,
            faireUsdWholesalePriceCents = 12_00L,
            faireEurRetailPriceCents = null,
            faireEurWholesalePriceCents = 8_00L,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "15",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(15_00L, USD.name),
                    wholesalePrice = FaireMoney(7_82L, USD.name), // 1500 * 0.5217
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(10_00L, EUR.name),
                    wholesalePrice = FaireMoney(5_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(7_00L, CAD.name),
                    wholesalePrice = FaireMoney(3_50L, CAD.name),
                ),
            ),
        )
    }

    @Test
    fun `does not use Faire preserved margin when Faire product option price doesn't have wholesale price`() {
        // USD WSP / RP = 1200 / 2300 = 0.5217.
        // This converts to a price conversion setting with
        // retail_price_percentage = 100 and wholesale_price_percentage = 52.17
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 23_00L,
            faireUsdWholesalePriceCents = 12_00L,
            faireEurRetailPriceCents = 17_00L,
            faireEurWholesalePriceCents = null,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "15",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(15_00L, USD.name),
                    wholesalePrice = FaireMoney(7_82L, USD.name), // 1500 * 0.5217
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(10_00L, EUR.name),
                    wholesalePrice = FaireMoney(5_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(7_00L, CAD.name),
                    wholesalePrice = FaireMoney(3_50L, CAD.name),
                ),
            ),
        )
    }

    @Test
    fun `use Faire preserved margin to calculate prices when wholesale price is the source of truth`() {
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 2_00L,
            wholesalePriceConversionPercentage = 1_00L,
        )

        // USD RP / WSP = 2300 / 1200 = 1.9167.
        // This converts to a price conversion setting with
        // retail_price_percentage = 191.67 (rounded up) and wholesale_price_percentage = 100

        // EUR RP / WSP = 1700L / 800L = 2.125.
        // This converts to a price conversion setting with
        // retail_price_percentage = 212.5 and wholesale_price_percentage = 100
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 23_00L,
            faireUsdWholesalePriceCents = 12_00L,
            faireEurRetailPriceCents = 17_00L,
            faireEurWholesalePriceCents = 8_00L,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "15",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(28_75L, USD.name), // 1500 * 1.9167
                    wholesalePrice = FaireMoney(15_00L, USD.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(21_25L, EUR.name), // 1000 * 2.125
                    wholesalePrice = FaireMoney(10_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(14_00L, CAD.name),
                    wholesalePrice = FaireMoney(7_00L, CAD.name),
                ),
            ),
        )

        // simulate slight price change on Faire for EUR again
        // EUR RP / WSP = 2123L / 1000L = 2.123.
        // This converts to a price conversion setting with
        // retail_price_percentage = 212.3 and wholesale_price_percentage = 100
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 28_75L,
            faireUsdWholesalePriceCents = 15_00L,
            faireEurRetailPriceCents = 21_23L,
            faireEurWholesalePriceCents = 10_00L,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "18",
                    ),
                ),
            ),
        )

        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(34_50L, USD.name), // 1800 * 1.9167
                    wholesalePrice = FaireMoney(18_00L, USD.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(21_23L, EUR.name), // 1000 * 2.123
                    wholesalePrice = FaireMoney(10_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(14_00L, CAD.name),
                    wholesalePrice = FaireMoney(7_00L, CAD.name),
                ),
            ),
        )
    }

    @Test
    fun `throw an exception if neither of the price percentage is 100`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.price_conversion_settings.retail_price_percentage = 1_20L
            session.update(dbBrandLink)
        }

        jobResultsTracker.trackResultsFor<FaireBrandPricePusherJob>()

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "15",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        assertThat(TestErrorAppender.takeEntries().single().message)
            .contains("One of the price conversion setting percentages must be 100")

        val jobResult = jobResultsTracker.getJobRunResults<FaireBrandPricePusherJob>().single()
        assertThat(jobResult.state).isEqualTo(ABORTED)

        // prices are unchanged
        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(12_00L, USD.name),
                    wholesalePrice = FaireMoney(6_00L, USD.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(8_00L, EUR.name),
                    wholesalePrice = FaireMoney(4_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(7_00L, CAD.name),
                    wholesalePrice = FaireMoney(3_50L, CAD.name),
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `use Faire preserved margin to calculate prices when turning on price sync and re-pushing all prices`() {
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 2_00L,
            wholesalePriceConversionPercentage = 1_00L,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "18",
                    ),
                ),
                PresentmentPrice(
                    price = Price(
                        currencyCode = EUR.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 34_50L,
            faireUsdWholesalePriceCents = 18_00L,
            faireEurRetailPriceCents = 21_23L,
            faireEurWholesalePriceCents = 10_00L,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = false),
            ),
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "20",
                    ),
                ),
            ),
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = true),
                repushAllPrices = true,
            ),
        )

        assertFaireProductOptionPriceToUpdateViaInternalApi(
            expectedFaireProductOptionPriceToUpdate = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(38_33L, USD.name),
                    wholesalePrice = FaireMoney(20_00L, USD.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(21_23L, EUR.name),
                    wholesalePrice = FaireMoney(10_00L, EUR.name),
                ),
                InternalProductOption.Price(
                    retailPrice = FaireMoney(14_00L, CAD.name),
                    wholesalePrice = FaireMoney(7_00L, CAD.name),
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `when margin is updated and margin should be preserved, the prices with the previous margin should be updated with the new margin`() {
        replicateFaireProductOptionsUSDPrices()

        assertThatTheFaireProductOptionHadThePricesReplicated()

        // set wholesale prices to be 60% of the retail price
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 100,
            wholesalePriceConversionPercentage = 60L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        replicateFaireProductOptionsUSDPrices()

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "200",
                    ),
                ),
            ),
        )

        replicateFaireProductOptionsUSDPrices()

        // ensure wholesale price set to 120_00L, retail price set to 200_00L
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(200_00L, USD.name),
                wholesalePrice = FaireMoney(120_00L, USD.name),
            ),
        )

        // this must update wholesale price to 100_00L
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 100L,
            wholesalePriceConversionPercentage = 50L,
            requestTransformer = { it.copy(repushAllPrices = true) },
        )

        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(200_00L, USD.name),
                wholesalePrice = FaireMoney(100_00L, USD.name),
            ),
        )
    }

    @Test
    @RunJobs
    fun `when margin is updated and should be preserved, the prices with custom margin should not be updated with the new margin`() {
        // set retail prices to be 2x the wholesale price
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 200L,
            wholesalePriceConversionPercentage = 100L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        // change a price on Faire to have a custom margin, now 5x the wholesale price
        serviceEventFixture.updateProductOption(faireProductOptionToken) { optionEvent ->
            optionEvent.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                        retailPrice = FaireMoney(amountCents = 50_00L, currency = USD.name),
                        wholesalePrice = FaireMoney(amountCents = 10_00L, currency = USD.name),
                    ),
                ),
            )
        }

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "100",
                    ),
                ),
            ),
        )

        // now update the default margin to be 3x the wholesale price
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 300L,
            wholesalePriceConversionPercentage = 100L,
            requestTransformer = { it.copy(repushAllPrices = true) },
        )

        // the price with custom margin should not have its margin updated
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(500_00L, USD.name), // still 5x times the wholesale price
                wholesalePrice = FaireMoney(100_00L, USD.name),
            ),
        )
    }

    @Test
    @RunJobs
    fun `when margin is updated and should not be preserved, prices with the previous default margin should be updated with the new margin`() {
        // set retail prices to be 2x the wholesale price
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 200L,
            wholesalePriceConversionPercentage = 100L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "10",
                    ),
                ),
            ),
        )

        // ensure wholesale price set to 10, retail price set to 20
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(20_00L, USD.name),
                wholesalePrice = FaireMoney(10_00L, USD.name),
            ),
        )

        // this must update retail price to 30
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 300L,
            wholesalePriceConversionPercentage = 100L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(30_00L, USD.name),
                wholesalePrice = FaireMoney(10_00L, USD.name),
            ),
        )
    }

    @Test
    fun `when margin is updated and should not be preserved, prices with the custom margin should be updated with the new margin`() {
        // set retail prices to be 2x the wholesale price
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 200L,
            wholesalePriceConversionPercentage = 100L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        // change a price on Faire to have a custom margin, now 5x the wholesale price
        serviceEventFixture.updateProductOption(faireProductOptionToken) { optionEvent ->
            optionEvent.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
                        retailPrice = FaireMoney(amountCents = 50_00L, currency = USD.name),
                        wholesalePrice = FaireMoney(amountCents = 10_00L, currency = USD.name),
                    ),
                ),
            )
        }

        // set a price on Shopify, not synced yet
        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "100",
                    ),
                ),
            ),
        )

        // now update the default margin to be 3x the wholesale price
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 300L,
            wholesalePriceConversionPercentage = 100L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        // the price with custom margin should have its margin updated
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(300_00L, USD.name), // now 3x times the wholesale price
                wholesalePrice = FaireMoney(100_00L, USD.name),
            ),
        )
    }

    @Test
    @RunJobs
    fun `when the margin on Faire is within the default margin tolerance, the default margin is used to sync prices`() {
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 100L,
            wholesalePriceConversionPercentage = 50L,
            requestTransformer = { requestWithDefaultSyncingAndRepush(it) },
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "100",
                    ),
                ),
            ),
        )

        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(100_00L, USD.name),
                wholesalePrice = FaireMoney(50_00L, USD.name),
            ),
        )

        // set a custom margin of 49.5% on Faire
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 100_00L,
            faireUsdWholesalePriceCents = 49_50L,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "200",
                    ),
                ),
            ),
        )

        // margin on Faire is reset to the default margin (50%)
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(200_00L, USD.name),
                wholesalePrice = FaireMoney(100_00L, USD.name),
            ),
        )

        // set a custom margin of 50.5% on Faire
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 200_00L,
            faireUsdWholesalePriceCents = 101_00L,
        )

        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "100",
                    ),
                ),
            ),
        )

        // margin on Faire is reset to the default margin (50%)
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(100_00L, USD.name),
                wholesalePrice = FaireMoney(50_00L, USD.name),
            ),
        )
    }

    @Test
    @RunJobs
    fun `SOT_ONLY_SYNCING updates SOT price and preserves existing non-SOT Faire price when repushing all prices`() {
        // Set up price conversion with retail as SOT (retail_price_percentage = 100%)
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 100L,
            wholesalePriceConversionPercentage = 50L,
        )

        // Enable SOT_ONLY_SYNCING preference
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )

        // Set an existing Faire price with a manually-curated wholesale price (non-SOT)
        // and replicate to DbFaireBrandProductOptionPrice
        replicateDbFaireBrandProductOptionPriceEntity(
            faireUsdRetailPriceCents = 50_00L, // $50.00
            faireUsdWholesalePriceCents = 30_00L, // $30.00 — manually curated, should be preserved
        )

        // Update Shopify retail price to $40.00 first so the repush reads the new SOT price
        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = Price(
                        currencyCode = USD.name,
                        amount = "40",
                    ),
                ),
            ),
        )

        // Repush all prices: the preserved wholesale should survive
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = true),
                repushAllPrices = true,
            ),
        )

        // Retail (SOT) should be updated to $40.00; wholesale should stay at $30.00 (preserved)
        assertFaireProductOptionToUpdateViaInternalApiContainsPrice(
            InternalProductOption.Price(
                retailPrice = FaireMoney(40_00L, USD.name),
                wholesalePrice = FaireMoney(30_00L, USD.name),
            ),
        )
    }

    @Test
    @RunJobs
    fun `SOT_ONLY_SYNCING skips currencies with no corresponding Faire price`() {
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = 100L,
            wholesalePriceConversionPercentage = 50L,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(priceSyncPreferenceSelection = PRICE_SYNC_SOT_ONLY_SYNCING),
            ),
        )

        // Add GBP to Shopify — GBP was never pushed in @BeforeEach so it has no Faire price
        updateShopifyProductPrices(
            presentmentPrices = listOf(
                PresentmentPrice(price = Price(currencyCode = USD.name, amount = "12")),
                PresentmentPrice(price = Price(currencyCode = EUR.name, amount = "8")),
                PresentmentPrice(price = Price(currencyCode = CAD.name, amount = "7")),
                PresentmentPrice(price = Price(currencyCode = GBP.name, amount = "9")),
            ),
        )

        // GBP has no corresponding Faire price so it must be skipped in SOT-only mode
        val productOption = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().options.single()
        assertThat(productOption.prices).noneMatch {
            it.retailPrice?.currency == GBP.name || it.wholesalePrice?.currency == GBP.name
        }
    }

    private fun updateShopifyProductPrices(
        presentmentPrices: List<PresentmentPrice>,
    ) {
        val shopifyProductWithUpdatedPresentmentPrice = shopifyProduct.replaceVariantPresentmentPrices(
            presentmentPrices = presentmentPrices,
        )
        shopifyClient.updateProduct(
            product = shopifyProductWithUpdatedPresentmentPrice,
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()
    }

    private fun assertFaireProductOptionPriceToUpdateViaInternalApi(
        expectedFaireProductOptionPriceToUpdate: List<InternalProductOption.Price>,
    ) {
        val productOption = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().options.single()
        assertThat(productOption.prices).hasSameElementsAs(expectedFaireProductOptionPriceToUpdate)
    }

    private fun assertFaireProductOptionToUpdateViaInternalApiContainsPrice(price: InternalProductOption.Price) {
        val productOption = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().options.single()
        assertThat(productOption.prices).contains(price)
    }

    private fun assertThatTheFaireProductOptionHadThePricesReplicated() {
        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProductOption = session.createYawnCriteria(DbFaireBrandProductOptionTable) { faireBrandProductOptions ->
                addEq(faireBrandProductOptions.token, faireProductOptionToken)
            }.uniqueResult()!!

            assertThat(dbFaireBrandProductOption.prices).isNotEmpty()
        }
    }

    private fun replicateFaireProductOptionsUSDPrices() {
        val products = brandFaireInternalClient.getAllProducts(requestedBrandToken = "brand-token")

        for (product in products) {
            for (productOption in product.options) {
                val productOptionUSDPrice = productOption.prices.firstOrNull { it.wholesalePrice?.currency == USD.name }
                    ?: continue

                replicateDbFaireBrandProductOptionPriceEntity(
                    faireUsdRetailPriceCents = productOptionUSDPrice.retailPrice!!.amountCents!!,
                    faireUsdWholesalePriceCents = productOptionUSDPrice.wholesalePrice!!.amountCents!!,
                )
            }
        }
    }

    private fun replicateDbFaireBrandProductOptionPriceEntity(
        faireUsdWholesalePriceCents: Long,
        faireUsdRetailPriceCents: Long,
        faireEurWholesalePriceCents: Long? = null,
        faireEurRetailPriceCents: Long? = null,
    ) {
        val faireUsdPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = USA.iso3166alpha3, countryGroup = NORTH_AMERICA),
            wholesalePrice = FaireMoney(amountCents = faireUsdWholesalePriceCents, currency = USD.name),
            retailPrice = FaireMoney(amountCents = faireUsdRetailPriceCents, currency = USD.name),
        )
        val faireEurPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = DEU.iso3166alpha3, countryGroup = EUROPE),
            wholesalePrice = FaireMoney(amountCents = faireEurWholesalePriceCents, currency = EUR.name),
            retailPrice = FaireMoney(amountCents = faireEurRetailPriceCents, currency = EUR.name),
        )

        serviceEventFixture.updateProductOption(faireProductOptionToken) { optionEvent ->
            optionEvent.copy(
                prices = listOf(
                    faireUsdPrice,
                    faireEurPrice,
                ),
            )
        }
    }

    private fun requestWithDefaultSyncingAndRepush(
        request: RetailerPosUpdateBrandSettingsRequest,
    ): RetailerPosUpdateBrandSettingsRequest {
        return request.copy(
            settings = request.settings!!.copy(priceSyncPreferenceSelection = PRICE_SYNC_DEFAULT_SYNCING),
            repushAllPrices = true,
        )
    }
}
