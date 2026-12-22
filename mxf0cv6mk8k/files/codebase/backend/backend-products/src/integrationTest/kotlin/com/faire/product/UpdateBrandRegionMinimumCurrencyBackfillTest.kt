package com.faire.product

import app.cash.backfila.embedded.Backfila
import com.faire.address.RetailerRegions.CHE_RETAILER_REGION
import com.faire.address.RetailerRegions.NOR_RETAILER_REGION
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.brand.BrandFinderModule
import com.faire.brand.BrandGetFeatureTestModule
import com.faire.brand.DbBrand
import com.faire.brand.getBrand
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.allMinimums
import com.faire.dates.BusinessDaysDataLoaderModule
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyChanger
import com.faire.orders.CoreShippingTimeEstimatorModule
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.toId
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.promotional_events.CorePromotionalEventsModule
import com.faire.proto.data.Brand
import com.faire.scenario.TestScenarioModule
import com.faire.scenario.TestScenarioRunner
import com.faire.test.feature.FeatureTestModules
import com.faire.test_scenario.FRABrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenario
import com.faire.users.BrandUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

@TagProductArea(ProductArea.BRAND_SHOP_CURRENCY)
@MiskTest(startService = true)
internal class UpdateBrandRegionMinimumCurrencyBackfillTest {
    @MiskTestModule
    private val module = FeatureTestModules.combine(
        ProductReadFeatureTestModule,
        ProductReadBrandUsersFeatureTestModule,
        BrandGetFeatureTestModule,
        TestScenarioModule,
        UpdateBrandRegionMinimumCurrencyBackfillModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var fraBrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenarioFactory:
        FRABrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenario.Factory

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        val scenario = testScenarioRunner.setup(
            fraBrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenarioFactory,
        )

        brandUser = scenario.brandUser
        brand = scenario.brand

        conversionRateRetriever.configureRate(EUR, USD, 2.511)
        conversionRateRetriever.configureRate(EUR, GBP, 0.8)
        conversionRateRetriever.configureRate(GBP, USD, 3.13875)
    }

    @Test
    fun `update Switzerland and Norway retailer region minimums to match shop currency with dryRun`() {
        // No currency mismatch yet, as the brand and its minimums both use EUR
        // Verify initial state - should have EUR as currency for both regions
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("EUR")

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("EUR")
        }

        // Change shop currency to USD to create a mismatch
        changeBrandShopCurrency(USD)

        // Run backfill with dryRun=true
        backfila.runBackfill<UpdateBrandRegionMinimumCurrencyBackfill>(
            dryRun = true,
        )

        // Verify nothing changed in dry run
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("EUR")

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("EUR")
        }
    }

    @Test
    fun `update Switzerland and Norway retailer region minimums after changing brand shop currency to USD`() {
        // First, change shop currency to USD to create a mismatch
        changeBrandShopCurrency(USD)

        // Verify initial state - shop currency is USD but minimums are still EUR
        assertThat(brandUser.getBrand().shopCurrency).isEqualTo(FaireCurrencyUnit.USD)
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("EUR")

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("EUR")
        }

        // Run backfill with dryRun=false
        backfila.runBackfill<UpdateBrandRegionMinimumCurrencyBackfill>(
            dryRun = false,
        )

        // Verify minimums are now in USD
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("USD")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("USD")
            assertThat(norMinimum.firstOrderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(100_00L, EUR), USD).amountCents,
            )
            assertThat(norMinimum.reorderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(50_00L, EUR), USD).amountCents,
            )

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("USD")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("USD")
            assertThat(cheMinimum.firstOrderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(200_00, EUR), USD).amountCents,
            )
            assertThat(cheMinimum.reorderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(150_00L, EUR), USD).amountCents,
            )
        }
    }

    @Test
    fun `update Switzerland and Norway retailer region minimums after changing brand shop currency to GBP`() {
        // Change the FRA brand's basedIn to GBR and change shop currency to GBP
        changeBrandShopCurrency(GBP)

        // Verify initial state - shop currency is GBP but minimums are still EUR
        assertThat(brandUser.getBrand().shopCurrency).isEqualTo(FaireCurrencyUnit.GBP)
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("EUR")

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("EUR")
        }

        // Run backfill
        backfila.runBackfill<UpdateBrandRegionMinimumCurrencyBackfill>(
            dryRun = false,
        )

        // Verify minimums are now in GBP
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("GBP")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("GBP")
            assertThat(norMinimum.firstOrderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(100_00L, EUR), GBP).amountCents,
            )
            assertThat(norMinimum.reorderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(50_00L, EUR), GBP).amountCents,
            )

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("GBP")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("GBP")
            assertThat(cheMinimum.firstOrderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(200_00, EUR), GBP).amountCents,
            )
            assertThat(cheMinimum.reorderMinimum?.amountCents).isEqualTo(
                moneyChanger.convert(moneyOf(150_00L, EUR), GBP).amountCents,
            )
        }
    }

    @Test
    fun `backfill ignores brands where minimums already match shop currency`() {
        // Initially shop currency and minimums are both EUR, so no update needed

        // Run backfill
        backfila.runBackfill<UpdateBrandRegionMinimumCurrencyBackfill>(
            dryRun = false,
        )

        // Verify minimums are still EUR (no change)
        with(brandUser.getBrand().allMinimums) {
            val norMinimum = this.single { it.retailerRegion == NOR_RETAILER_REGION }
            assertThat(norMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(norMinimum.reorderMinimum?.currency).isEqualTo("EUR")

            val cheMinimum = this.single { it.retailerRegion == CHE_RETAILER_REGION }
            assertThat(cheMinimum.firstOrderMinimum?.currency).isEqualTo("EUR")
            assertThat(cheMinimum.reorderMinimum?.currency).isEqualTo("EUR")
        }

        // The shop currency should still be EUR
        assertThat(brandUser.getBrand().shopCurrency).isEqualTo(FaireCurrencyUnit.EUR)
    }

    private fun changeBrandShopCurrency(currency: CurrencyUnit) {
        transactor.callPrimary { writeSession ->
            val dbBrand = writeSession.load(brand.id!!.toId<DbBrand>())
            dbBrand.shopCurrency = currency
            writeSession.update(dbBrand)
        }
    }
}

internal object UpdateBrandRegionMinimumCurrencyBackfillModule : KAbstractModule() {
    override fun configure() {
        install(BrandFinderModule)
        install(BusinessDaysDataLoaderModule)
        install(CorePromotionalEventsModule)
        install(CoreShippingTimeEstimatorModule)
        install(FakeFaireBackfilaModule)
        install(BackfillModule.create<UpdateBrandRegionMinimumCurrencyBackfill>())
    }
}
