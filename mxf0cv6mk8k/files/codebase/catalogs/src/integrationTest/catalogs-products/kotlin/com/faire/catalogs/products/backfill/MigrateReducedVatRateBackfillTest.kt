package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.address.Country
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.ReducedTaxRate
import com.faire.common.ReducedTaxRate.AUT_10_VAT
import com.faire.common.ReducedTaxRate.LTU_5_VAT
import com.faire.common.ReducedTaxRate.LTU_9_VAT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.TaxConfiguration
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.retailers.internal_service.InternalGetProductTaxProfileResponse
import com.faire.tax.FakeInternalProductTaxProfilesServiceApi
import com.google.common.hash.HashCode
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.retailers.internal_service.ReducedTaxRate as ProtoReducedTaxRate

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXES)
internal class MigrateReducedVatRateBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var internalProductTaxProfilesServiceApi: FakeInternalProductTaxProfilesServiceApi

    @Inject
    private lateinit var productTaxProfileManager: ProductTaxProfileManager

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    private val oldTaxConfiguration = TaxConfiguration(countryRates = mapOf("LTU" to 0.09)) // maps to LTU_9_VAT
    private val newTaxConfiguration = TaxConfiguration(countryRates = mapOf("LTU" to 0.05)) // maps to LTU_5_VAT

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().setBasedIn(Country.LTU).build()
        brandUser = brandUserTesterFactory.signUp(brand)

        stubProductTaxProfile(LTU_9_VAT)
        stubProductTaxProfile(LTU_5_VAT)
    }

    @Test
    fun `backfill migrates products from old rate to new rate`() {
        // Create products with old rate
        val product1 = productBuilderProvider.get()
            .addProductOptions(ProductOption(variations = listOf(ProductVariation("Size", "S"))))
            .getDraftProduct(brand.token.id)
        val product2 = productBuilderProvider.get()
            .addProductOptions(ProductOption(variations = listOf(ProductVariation("Size", "M"))))
            .getDraftProduct(brand.token.id)

        val createProduct1Response = brandUser.createProduct(product1, oldTaxConfiguration)
        val createProduct2Response = brandUser.createProduct(product2, oldTaxConfiguration)

        // Verify products have old rate
        assertThat(createProduct1Response.taxConfiguration).isEqualTo(oldTaxConfiguration)
        assertThat(createProduct2Response.taxConfiguration).isEqualTo(oldTaxConfiguration)

        // Run backfill in dry-run mode
        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = true,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        // Verify products still have old rate after dry-run
        val product1AfterDryRun = brandUser.getProduct(createProduct1Response.product!!.token!!)
        val product2AfterDryRun = brandUser.getProduct(createProduct2Response.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(product1AfterDryRun))
            .isEqualTo(oldTaxConfiguration)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(product2AfterDryRun))
            .isEqualTo(oldTaxConfiguration)

        // Run backfill for real
        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = false,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        // Verify products now have new rate
        val product1AfterMigration = brandUser.getProduct(createProduct1Response.product!!.token!!)
        val product2AfterMigration = brandUser.getProduct(createProduct2Response.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(product1AfterMigration))
            .isEqualTo(newTaxConfiguration)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(product2AfterMigration))
            .isEqualTo(newTaxConfiguration)
    }

    @Test
    fun `backfill is idempotent`() {
        // Create product with old rate
        val product = productBuilderProvider.get()
            .addProductOptions(ProductOption(variations = listOf(ProductVariation("Size", "S"))))
            .getDraftProduct(brand.token.id)

        val createProductResponse = brandUser.createProduct(product, oldTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(oldTaxConfiguration)

        // Run backfill first time
        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = false,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        // Verify product has new rate
        val productAfterFirstRun = brandUser.getProduct(createProductResponse.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(productAfterFirstRun))
            .isEqualTo(newTaxConfiguration)

        // Run backfill second time
        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = false,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        // Verify product still has new rate (not changed again)
        val productAfterSecondRun = brandUser.getProduct(createProductResponse.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(productAfterSecondRun))
            .isEqualTo(newTaxConfiguration)
    }

    @Test
    fun `backfill skips products without old rate`() {
        // Create product with new rate (not old rate)
        val product = productBuilderProvider.get()
            .addProductOptions(ProductOption(variations = listOf(ProductVariation("Size", "S"))))
            .getDraftProduct(brand.token.id)

        val createProductResponse = brandUser.createProduct(product, newTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(newTaxConfiguration)

        // Run backfill
        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = false,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        // Verify product still has new rate (unchanged)
        val productAfterBackfill = brandUser.getProduct(createProductResponse.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(productAfterBackfill))
            .isEqualTo(newTaxConfiguration)
    }

    @Test
    fun `backfill handles products with multiple options`() {
        // Create product with multiple options
        val product = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(variations = listOf(ProductVariation("Size", "S"))),
                ProductOption(variations = listOf(ProductVariation("Size", "M"))),
                ProductOption(variations = listOf(ProductVariation("Size", "L"))),
            )
            .getDraftProduct(brand.token.id)

        val createProductResponse = brandUser.createProduct(product, oldTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(oldTaxConfiguration)

        // Run backfill
        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = false,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        // Verify product has new rate
        val productAfterMigration = brandUser.getProduct(createProductResponse.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(productAfterMigration))
            .isEqualTo(newTaxConfiguration)

        // Verify all options
        val optionTokens = productAfterMigration.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        val profilesByOption = productTaxProfileManager.getTaxProfilesForOptions(optionTokens.toSet())

        assertThat(optionTokens).allSatisfy { optionToken ->
            assertThat(profilesByOption.getValue(optionToken).reducedRates).containsExactly(LTU_5_VAT)
        }
    }

    @Test
    fun `backfill validates parameters`() {
        // Create product with old rate
        val product = productBuilderProvider.get()
            .addProductOptions(ProductOption(variations = listOf(ProductVariation("Size", "S"))))
            .getDraftProduct(brand.token.id)

        val createProductResponse = brandUser.createProduct(product, oldTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(oldTaxConfiguration)

        // Test country mismatch for old rate
        assertThatThrownBy {
            backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
                dryRun = true,
                params = MigrateReducedVatRateBackfill.Parameters(
                    countryCode = ISO3166Alpha3.AUT.name,
                    oldReducedRateName = LTU_9_VAT.name, // Wrong country
                    newReducedRateName = LTU_5_VAT.name,
                ),
            )
        }.isIllegalArgumentException("Old reduced rate LTU_9_VAT is not for country AUT")

        // Test country mismatch for new rate
        assertThatThrownBy {
            backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
                dryRun = true,
                params = MigrateReducedVatRateBackfill.Parameters(
                    countryCode = ISO3166Alpha3.LTU.name,
                    oldReducedRateName = LTU_9_VAT.name,
                    newReducedRateName = ReducedTaxRate.AUT_10_VAT.name, // Wrong country
                ),
            )
        }.isIllegalArgumentException("New reduced rate AUT_10_VAT is not for country LTU")

        // Test same old and new rate
        assertThatThrownBy {
            backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
                dryRun = true,
                params = MigrateReducedVatRateBackfill.Parameters(
                    countryCode = ISO3166Alpha3.LTU.name,
                    oldReducedRateName = LTU_9_VAT.name,
                    newReducedRateName = LTU_9_VAT.name, // Same as old
                ),
            )
        }.isIllegalArgumentException("Old and new reduced rates must be different")
    }

    @Test
    fun `backfill keeps other country rates when migrating one country`() {
        stubProductTaxProfile(LTU_9_VAT, AUT_10_VAT)
        stubProductTaxProfile(LTU_5_VAT, AUT_10_VAT)
        stubProductTaxProfile(AUT_10_VAT)

        val twoCountryBrand = brandBuilderProvider.get()
            .setBasedIn(Country.LTU)
            .setShipsFrom(Country.AUT)
            .build()
        val twoCountryBrandUser = brandUserTesterFactory.signUp(twoCountryBrand)
        val twoCountryTaxConfiguration = TaxConfiguration(
            countryRates = mapOf(
                "LTU" to 0.09,
                "AUT" to 0.1,
            ),
        )
        val product = productBuilderProvider.get()
            .addProductOptions(ProductOption(variations = listOf(ProductVariation("Size", "S"))))
            .getDraftProduct(twoCountryBrand.token.id)
        val createProductResponse = twoCountryBrandUser.createProduct(product, twoCountryTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(twoCountryTaxConfiguration)

        backfila.runBackfill<MigrateReducedVatRateBackfill, _>(
            dryRun = false,
            params = MigrateReducedVatRateBackfill.Parameters(
                countryCode = ISO3166Alpha3.LTU.name,
                oldReducedRateName = LTU_9_VAT.name,
                newReducedRateName = LTU_5_VAT.name,
            ),
        )

        val productAfterMigration = twoCountryBrandUser.getProduct(createProductResponse.product!!.token!!)
        assertThat(productTaxProfileManager.getTaxConfigurationForProduct(productAfterMigration))
            .isEqualTo(
                TaxConfiguration(
                    countryRates = mapOf(
                        "LTU" to 0.05,
                        "AUT" to 0.1,
                    ),
                ),
            )
    }

    private fun stubProductTaxProfile(vararg rates: ReducedTaxRate) {
        val reducedRates = rates.toList()
        val reducedRatesHash = HashCode.fromBytes(ReducedTaxRate.hashReducedTaxRates(reducedRates)).toString()
        internalProductTaxProfilesServiceApi.responses[reducedRatesHash] = InternalGetProductTaxProfileResponse(
            reducedRatesHash = reducedRatesHash,
            reducedRates = reducedRates.map { ProtoReducedTaxRate.valueOf(it.name) },
        )
    }
}
