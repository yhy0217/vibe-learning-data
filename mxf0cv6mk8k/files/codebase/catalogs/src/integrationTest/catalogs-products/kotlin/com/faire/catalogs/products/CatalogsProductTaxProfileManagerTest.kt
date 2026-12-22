package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isIllegalArgumentException
import com.faire.api.isServiceException
import com.faire.brand.updateBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.FakeInternalBrandTaxRatesServiceApi
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.tax.queries.ProductOptionTaxProfileQueries
import com.faire.catalogs.persistence.tax.queries.ProductTaxProfileQueries
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.products.tax.ProductOptionTaxProfileEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.ReducedTaxRate
import com.faire.common.ReducedTaxRate.AUT_10_VAT
import com.faire.common.ReducedTaxRate.CAN_0_CANADIAN_TAX
import com.faire.common.ReducedTaxRate.GBR_0_VAT
import com.faire.common.ReducedTaxRate.IRL_0_VAT
import com.faire.common.ReducedTaxRate.IRL_4_8_VAT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.findPrice
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.CanadaFullyReduced
import com.faire.proto.data.CanadaSubNationalOverrides
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.SubNationalTaxOverride
import com.faire.proto.data.SubNationalTaxOverride.OverrideType.EXEMPT
import com.faire.proto.data.TaxConfiguration
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.retailers.internal_service.InternalGetProductTaxProfileResponse
import com.faire.settings.CoreTaxSetting.ENABLE_CANADA_PRODUCT_TAX_TREATMENT_EDITOR_261116
import com.faire.settings.SettingsMutator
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

private const val INVALID_CANADA_JURISDICTIONS_MESSAGE = "Invalid Canada tax treatment jurisdictions: [AB]"
private const val RENAMED_PRODUCT_NAME = "Renamed product"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXES)
internal class CatalogsProductTaxProfileManagerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var internalProductTaxProfilesServiceApi: FakeInternalProductTaxProfilesServiceApi

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalBrandTaxRatesServiceApi: FakeInternalBrandTaxRatesServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productTaxProfileManager: ProductTaxProfileManager

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var productWithOneOption: Product
    private lateinit var productWithTwoOptions: Product

    private val productOptions = listOf(
        ProductOption(
            variations = listOf(ProductVariation("Size", "S")),
        ),
        ProductOption(
            variations = listOf(ProductVariation("Size", "L")),
        ),
    )

    private val autTaxConfiguration = TaxConfiguration(countryRates = mapOf("AUT" to 0.1)) // maps to AUT_10_VAT
    private val irlTaxConfiguration = TaxConfiguration(countryRates = mapOf("IRL" to 0.048)) // maps to IRL_4_8_VAT
    private val autAndIrlTaxConfiguration = TaxConfiguration(
        countryRates = mapOf(
            "AUT" to 0.1,
            "IRL" to 0.048,
        ),
    )
    private val gbrAndIrlTaxConfiguration = TaxConfiguration(
        countryRates = mapOf(
            "GBR" to 0.0,
            "IRL" to 0.0,
        ),
    )

    private val fullyReducedCanada = CanadaTaxTreatment(fullyReduced = CanadaFullyReduced())
    private val allProvincesExemptCanada = provinciallyExemptCanada(
        listOf("BC", "MB", "NB", "NL", "NS", "ON", "PE", "QC", "SK"),
    )
    private val legacyCanadaTaxConfiguration = TaxConfiguration(countryRates = mapOf("CAN" to 0.0))
    private val invalidCanadaTaxConfiguration = TaxConfiguration(canada = provinciallyExemptCanada(listOf("AB")))

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().setBasedIn(Country.AUT).build()
        brandUser = brandUserTesterFactory.signUp(brand)
        productWithOneOption = productBuilderProvider.get()
            .addProductOptions(productOptions[0])
            .getDraftProduct(brand.token.id)
        productWithTwoOptions = productBuilderProvider.get()
            .addProductOptions(productOptions[0], productOptions[1])
            .getDraftProduct(brand.token.id)

        stubProductTaxProfile(AUT_10_VAT)
        stubProductTaxProfile(IRL_4_8_VAT)
    }

    @Test
    fun `create product option tax profile with new product tax profile`() {
        val createProductResponse = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(autTaxConfiguration)
    }

    @Test
    fun `create product option tax profile with existing product tax profile`() {
        val createProductWithOneOptionResponse = brandUser.createProduct(productWithOneOption, autTaxConfiguration)
        assertThat(createProductWithOneOptionResponse.taxConfiguration).isEqualTo(autTaxConfiguration)
        val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(listOf(AUT_10_VAT))
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile =
                ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)!!
            assertThat(reducedRatesHash).isEqualTo(dbProductTaxProfile.reduceRatesSha256Hash)
        }

        val createProductWithTwoOptionsResponse = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration)
        assertThat(createProductWithTwoOptionsResponse.taxConfiguration).isEqualTo(autTaxConfiguration)

        val singleOptionToken = createProductWithOneOptionResponse.product!!.options.single().token!!
        val createdProductWithTwoOptions = createProductWithTwoOptionsResponse.product!!
        val firstOptionToken = createdProductWithTwoOptions.options[0].token!!
        val secondOptionToken = createdProductWithTwoOptions.options[1].token!!
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile =
                ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)!!
            val dbSingleOptionProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                session = session,
                productOptionToken = singleOptionToken.toToken(),
            )
            val dbFirstOptionProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                session = session,
                productOptionToken = firstOptionToken.toToken(),
            )
            val dbSecondOptionProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                session = session,
                productOptionToken = secondOptionToken.toToken(),
            )

            // Everything should use the same underlying profile
            assertThat(dbSingleOptionProfile!!.productTaxProfile!!.id).isEqualTo(dbProductTaxProfile.id)
            assertThat(dbFirstOptionProfile!!.productTaxProfile!!.id).isEqualTo(dbProductTaxProfile.id)
            assertThat(dbSecondOptionProfile!!.productTaxProfile!!.id).isEqualTo(dbProductTaxProfile.id)
        }
    }

    @Test
    fun `update product option tax profile with new product tax profile`() {
        val createdProduct = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration).product!!
        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(
                defaultShippingCountry = Country.IRL,
            )
        }
        val updateProductResponse = brandUser.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = irlTaxConfiguration,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isEqualTo(irlTaxConfiguration)
        val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(listOf(IRL_4_8_VAT))
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile =
                ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)!!
            assertThat(reducedRatesHash).isEqualTo(dbProductTaxProfile.reduceRatesSha256Hash)
        }
    }

    @Test
    fun `update product option tax profile with existing product tax profile`() {
        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(
                defaultShippingCountry = Country.IRL,
            )
        }
        val createProductWithOneOptionResponse = brandUser.createProduct(productWithOneOption, irlTaxConfiguration)
        assertThat(createProductWithOneOptionResponse.taxConfiguration).isEqualTo(irlTaxConfiguration)

        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(
                defaultShippingCountry = Country.AUT,
            )
        }
        val createdProductWithTwoOptions = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration).product!!
        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(
                defaultShippingCountry = Country.IRL,
            )
        }
        val updateProductWithTwoOptionsResponse = brandUser.updateProduct(
            createdProductWithTwoOptions.toBrandProductUpdate(),
            taxConfiguration = irlTaxConfiguration,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductWithTwoOptionsResponse.taxConfiguration).isEqualTo(irlTaxConfiguration)

        val updatedProductWithTwoOptions = updateProductWithTwoOptionsResponse.product!!
        val optionTokensToCheck = listOf(
            createProductWithOneOptionResponse.product!!.options.single().token!!,
            updatedProductWithTwoOptions.options[0].token!!,
            updatedProductWithTwoOptions.options[1].token!!,
        )
        val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(listOf(IRL_4_8_VAT))
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile = ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)
            for (optionToken in optionTokensToCheck) {
                val dbOptionProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                    session = session,
                    productOptionToken = optionToken.toToken(),
                )
                // Everything should use the same underlying profile
                assertThat(dbOptionProfile!!.productTaxProfile!!.id).isEqualTo(dbProductTaxProfile!!.id)
            }
        }
    }

    @Test
    fun `clear product option tax profile`() {
        val createProductResponse = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(autTaxConfiguration)

        val updateProductResponse = brandUser.updateProduct(
            product = createProductResponse.product!!.toBrandProductUpdate(),
            taxConfiguration = null,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isNull()
    }

    @Test
    fun `update deleted product option tax profile with new product tax profile`() {
        val createdProduct = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration).product!!
        var updateProductResponse = brandUser.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = null,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isNull()

        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(
                defaultShippingCountry = Country.IRL,
            )
        }
        updateProductResponse = brandUser.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = irlTaxConfiguration,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isEqualTo(irlTaxConfiguration)
    }

    @Test
    fun `update deleted product option tax profile with existing product tax profile`() {
        val createdProduct = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration).product!!
        var updateProductResponse = brandUser.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = null,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isNull()

        updateProductResponse = brandUser.updateProduct(
            updateProductResponse.product!!.toBrandProductUpdate(),
            taxConfiguration = autTaxConfiguration,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isEqualTo(autTaxConfiguration)
    }

    @Test
    fun `new product options are applied with product tax profile of existing product options when updating product`() {
        val createdProduct = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration).product!!
        val createdProductOptions = createdProduct.options
        val createdProductVariationMap = createdProduct.variationMap

        val newPricesForProductOptions = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                wholesalePrice = createdProductOptions.first().findPrice(ISO3166Alpha3.USA)?.wholesalePrice,
                retailPrice = createdProductOptions.first().findPrice(ISO3166Alpha3.USA)?.retailPrice,
            ),
        )
        val newProductOptions = listOf(
            ProductOption(
                variations = listOf(ProductVariation("Size", "M")),
                prices = newPricesForProductOptions,
            ),
            ProductOption(
                variations = listOf(ProductVariation("Size", "XL")),
                prices = newPricesForProductOptions,
            ),
        )

        val newVariationMapEntryValues = listOf(
            ProductVariationMap.Entry.Value(value_ = "M"),
            ProductVariationMap.Entry.Value(value_ = "XL"),
        )
        val newVariationMap = createdProductVariationMap!!.copy(
            entries = createdProductVariationMap.entries.map { entry ->
                entry.copy(
                    values = listOf(),
                    entryValues = entry.entryValues + newVariationMapEntryValues,
                )
            },
        )

        val productWithNewOptions = createdProduct.copy(
            options = createdProductOptions + newProductOptions,
            variationMap = newVariationMap,
        )
        val updateProductResponse = brandUser.updateProduct(
            product = productWithNewOptions.toBrandProductUpdate(),
            updateTaxConfiguration = false,
        )
        assertThat(updateProductResponse.taxConfiguration).isEqualTo(autTaxConfiguration)

        val updatedProductOptions = updateProductResponse.product!!.options
        val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(listOf(AUT_10_VAT))
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile =
                ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)!!
            for (updatedProductOption in updatedProductOptions) {
                val optionProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                    session = session,
                    productOptionToken = updatedProductOption.token!!.toToken(),
                )!!
                assertThat(optionProfile.productTaxProfile!!.id).isEqualTo(dbProductTaxProfile.id)
            }
        }
    }

    @Test
    fun `get product with response that contains tax configuration if product has one`() {
        val createdProduct = brandUser.createProduct(productWithTwoOptions, autTaxConfiguration).product!!
        val productToken = createdProduct.token!!
        val productResponse = brandUser.getBrandProductResponse(productToken.toToken())
        assertThat(productResponse.productTaxConfigurations).isEqualTo(mapOf(productToken to autTaxConfiguration))
    }

    // TODO(ryan.orr): add tests for validating all product options must have same product tax profile

    @Test
    fun `throw error when creating or updating product with tax configuration that has an invalid country`() {
        val invalidTaxConfiguration = TaxConfiguration(countryRates = mapOf("INVALID" to 0.1))
        assertThatThrownBy {
            brandUser.createProduct(productWithTwoOptions, invalidTaxConfiguration)
        }.isIllegalArgumentException(
            "Unable to parse reduced rates from tax configuration: $invalidTaxConfiguration",
        )
        assertThat(TestErrorAppender.takeLastMessageContaining("Unable to parse reduced rate"))
            .contains("(INVALID, 0.1)")

        val createdProduct = brandUser.createProduct(productWithTwoOptions).product!!
        assertThatThrownBy {
            brandUser.updateProduct(
                product = createdProduct.toBrandProductUpdate(),
                taxConfiguration = invalidTaxConfiguration,
                updateTaxConfiguration = true,
            )
        }.isIllegalArgumentException(
            "Unable to parse reduced rates from tax configuration: $invalidTaxConfiguration",
        )
        assertThat(TestErrorAppender.takeLastMessageContaining("Unable to parse reduced rate"))
            .contains("(INVALID, 0.1)")
    }

    @Test
    fun `throw error when creating or updating product with tax configuration that has an invalid rate`() {
        val invalidTaxConfiguration = TaxConfiguration(countryRates = mapOf("AUT" to 0.99))
        assertThatThrownBy {
            brandUser.createProduct(productWithTwoOptions, invalidTaxConfiguration)
        }.isIllegalArgumentException(
            "Unable to parse reduced rates from tax configuration: $invalidTaxConfiguration",
        )
        assertThat(TestErrorAppender.takeLastMessageContaining("Unable to parse reduced rate"))
            .contains("(AUT, 0.99)")

        val createdProduct = brandUser.createProduct(productWithTwoOptions).product!!
        assertThatThrownBy {
            brandUser.updateProduct(
                product = createdProduct.toBrandProductUpdate(),
                taxConfiguration = invalidTaxConfiguration,
                updateTaxConfiguration = true,
            )
        }.isIllegalArgumentException(
            "Unable to parse reduced rates from tax configuration: $invalidTaxConfiguration",
        )
        assertThat(TestErrorAppender.takeLastMessageContaining("Unable to parse reduced rate"))
            .contains("(AUT, 0.99)")
    }

    @Test
    fun `create and update product with tax configuration that has multiple eligible tax rates`() {
        serviceEventFixture.updateBrand(brand.token) { event ->
            event.copy(
                defaultShippingCountry = Country.IRL,
            )
        }
        stubProductTaxProfile(AUT_10_VAT, IRL_4_8_VAT)

        val createProductResponse = brandUser.createProduct(productWithTwoOptions, autAndIrlTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(autAndIrlTaxConfiguration)

        val createdProductToken = createProductResponse.product!!.token!!
        val productResponse = brandUser.getBrandProductResponse(createdProductToken.toToken())
        assertThat(productResponse.productTaxConfigurations)
            .isEqualTo(mapOf(createdProductToken to autAndIrlTaxConfiguration))

        val createdProduct = brandUser.createProduct(productWithOneOption).product!!
        val updateProductResponse = brandUser.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = autAndIrlTaxConfiguration,
            updateTaxConfiguration = true,
        )
        assertThat(updateProductResponse.taxConfiguration).isEqualTo(autAndIrlTaxConfiguration)

        val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(listOf(AUT_10_VAT, IRL_4_8_VAT))
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile =
                ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)!!
            assertThat(dbProductTaxProfile.reducedRates).containsExactlyInAnyOrder(AUT_10_VAT, IRL_4_8_VAT)
            val optionTokens = (createProductResponse.product!!.options + updateProductResponse.product!!.options)
                .map { it.token!! }
            for (optionToken in optionTokens) {
                val dbOptionProfile = ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(
                    session = session,
                    productOptionToken = optionToken.toToken(),
                )
                assertThat(dbOptionProfile!!.productTaxProfile!!.id).isEqualTo(dbProductTaxProfile.id)
            }
        }
    }

    @Test
    fun `create product with tax rates for ships from and based in countries`() {
        val brandEvent = brandBuilderProvider.get()
            .setBasedIn(Country.IRL)
            .setShipsFrom(Country.GBR)
            .build()
        val shipsFromBasedInBrandUser = brandUserTesterFactory.signUp(brandEvent)
        stubProductTaxProfile(GBR_0_VAT, IRL_0_VAT)

        val product = productBuilderProvider.get()
            .addProductOptions(productOptions[0])
            .getDraftProduct(brandEvent.token.id)
        val createProductResponse = shipsFromBasedInBrandUser.createProduct(product, gbrAndIrlTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(gbrAndIrlTaxConfiguration)

        val reducedRatesHash = ReducedTaxRate.hashReducedTaxRates(listOf(GBR_0_VAT, IRL_0_VAT))
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfile =
                ProductTaxProfileQueries.singleByReducedRateHashOrNull(session, reducedRatesHash)!!
            assertThat(dbProductTaxProfile.reducedRates).containsExactlyInAnyOrder(GBR_0_VAT, IRL_0_VAT)
        }
    }

    @Test
    fun `throw error when creating or updating product with tax configuration invalid for the brand's country`() {
        assertThatThrownBy {
            brandUser.createProduct(productWithTwoOptions, irlTaxConfiguration)
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
            .hasLocalizedMessageContaining("Reduced tax rate is invalid for brand's country")

        val createdProduct = brandUser.createProduct(productWithTwoOptions).product!!
        assertThatThrownBy {
            brandUser.updateProduct(
                product = createdProduct.toBrandProductUpdate(),
                taxConfiguration = irlTaxConfiguration,
                updateTaxConfiguration = true,
            )
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
            .hasLocalizedMessageContaining("Reduced tax rate is invalid for brand's country")
    }

    @Test
    fun `throw error when tax configuration uses iso aliases for the same country`() {
        val brandEvent = brandBuilderProvider.get().setBasedIn(Country.GBR).build()
        val gbrBrandUser = brandUserTesterFactory.signUp(brandEvent)
        val productForDuplicateAliases = productBuilderProvider.get()
            .addProductOptions(productOptions[0])
            .getDraftProduct(brandEvent.token.id)
        val productForConflictingAliases = productBuilderProvider.get()
            .addProductOptions(productOptions[0])
            .getDraftProduct(brandEvent.token.id)
        val duplicateAliasTaxConfiguration = TaxConfiguration(
            countryRates = mapOf(
                "GB" to 0.0,
                "GBR" to 0.0,
            ),
        )
        val conflictingAliasTaxConfiguration = TaxConfiguration(
            countryRates = mapOf(
                "GB" to 0.0,
                "GBR" to 0.05,
            ),
        )

        assertThatThrownBy {
            gbrBrandUser.createProduct(productForDuplicateAliases, duplicateAliasTaxConfiguration)
        }.isIllegalArgumentException(
            "Unable to parse reduced rates from tax configuration: $duplicateAliasTaxConfiguration",
        )
        assertThatThrownBy {
            gbrBrandUser.createProduct(productForConflictingAliases, conflictingAliasTaxConfiguration)
        }.isIllegalArgumentException(
            "Unable to parse reduced rates from tax configuration: $conflictingAliasTaxConfiguration",
        )
    }

    @Test
    fun `throw error when tax configuration uses default shipping country while ships from is set`() {
        val brandEvent = brandBuilderProvider.get()
            .setBasedIn(Country.AUT)
            .setShipsFrom(Country.GBR)
            .build()
        val gbrAutBrandUser = brandUserTesterFactory.signUp(brandEvent)
        serviceEventFixture.updateBrand(brandEvent.token) { event ->
            event.copy(
                defaultShippingCountry = Country.IRL,
            )
        }
        val product = productBuilderProvider.get()
            .addProductOptions(productOptions[0])
            .getDraftProduct(brandEvent.token.id)

        assertThatThrownBy {
            gbrAutBrandUser.createProduct(product, irlTaxConfiguration)
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
            .hasLocalizedMessageContaining("Reduced tax rate is invalid for brand's country")

        stubProductTaxProfile(AUT_10_VAT, GBR_0_VAT)
        val gbrAndAutTaxConfiguration = TaxConfiguration(
            countryRates = mapOf(
                "GBR" to 0.0,
                "AUT" to 0.1,
            ),
        )
        val createProductResponse = gbrAutBrandUser.createProduct(product, gbrAndAutTaxConfiguration)
        assertThat(createProductResponse.taxConfiguration).isEqualTo(gbrAndAutTaxConfiguration)
    }

    @Test
    fun `throw error when tax configuration includes a rate invalid for the brand`() {
        assertThatThrownBy {
            brandUser.createProduct(productWithTwoOptions, autAndIrlTaxConfiguration)
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
            .hasLocalizedMessageContaining("Reduced tax rate is invalid for brand's country")

        val createdProduct = brandUser.createProduct(productWithTwoOptions).product!!
        assertThatThrownBy {
            brandUser.updateProduct(
                product = createdProduct.toBrandProductUpdate(),
                taxConfiguration = autAndIrlTaxConfiguration,
                updateTaxConfiguration = true,
            )
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
            .hasLocalizedMessageContaining("Reduced tax rate is invalid for brand's country")
    }

    @Test
    fun `linking tax profile to option emits event`() {
        // Creating a product referencing this tax rate will cause the tax profile to be created.
        val createProductWithOneOptionResponse = brandUser.createProduct(productWithOneOption, autTaxConfiguration)
        assertThat(createProductWithOneOptionResponse.taxConfiguration).isEqualTo(autTaxConfiguration)
        val optionToken =
            createProductWithOneOptionResponse.product!!.options.single().token!!.toToken<PRODUCT_OPTION>()

        val hash = ReducedTaxRate.hashReducedTaxRates(listOf(AUT_10_VAT))
        // Assert the DB entity was created
        transactor.callPrimaryReadOnly { session ->
            val dbProductOptionTaxProfile =
                ProductOptionTaxProfileQueries.singleOrNullByProductOptionToken(session, optionToken)
            assertThat(dbProductOptionTaxProfile!!.productTaxProfile!!.reduceRatesSha256Hash).isEqualTo(hash)
        }

        // Require that the event is correctly encoded.
        with(eventBus.takeEvents<ProductOptionTaxProfileEvent>().single()) {
            assertThat(reducedRatesSha256Hash).isNotNull()
            assertThat(HashCode.fromString(reducedRatesSha256Hash!!).asBytes()).isEqualTo(hash)
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(brandToken).isEqualTo(brandToken)
        }

        // Unlink the reduced rate from the product option.
        brandUser.updateProduct(
            createProductWithOneOptionResponse.product!!.toBrandProductUpdate(),
            taxConfiguration = null,
            updateTaxConfiguration = true,
        )

        // there should be a new event but the hash should be empty because it was unlinked.
        with(eventBus.takeEvents<ProductOptionTaxProfileEvent>().single()) {
            assertThat(reducedRatesSha256Hash).isNull()
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(brandToken).isEqualTo(brandToken)
        }
    }

    @Test
    fun `fully reduced canada treatment round trips`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(fullyReducedCanada)
        val taxConfiguration = TaxConfiguration(canada = fullyReducedCanada)

        assertSetAndReadBack(canadaUser, taxConfiguration)
    }

    @Test
    fun `provincially exempt canada treatment round trips`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(allProvincesExemptCanada)
        val taxConfiguration = TaxConfiguration(canada = allProvincesExemptCanada)

        assertSetAndReadBack(canadaUser, taxConfiguration)
    }

    @Test
    fun `provincially exempt canada treatment with no provinces round trips`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        val noProvincesExemptCanada = provinciallyExemptCanada(listOf())
        stubCanadaTaxProfile(noProvincesExemptCanada)
        val taxConfiguration = TaxConfiguration(canada = noProvincesExemptCanada)

        assertSetAndReadBack(canadaUser, taxConfiguration)
    }

    @Test
    fun `legacy canada reduced rate stays a reduced rate and reads back as fully reduced`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubProductTaxProfile(CAN_0_CANADIAN_TAX)
        val productToken = canadaUser.createProductToken()
        val echoedTaxConfiguration = legacyCanadaTaxConfiguration.copy(canada = fullyReducedCanada)

        assertSetAndGet(productToken, legacyCanadaTaxConfiguration, expected = echoedTaxConfiguration)
        assertSetAndGet(productToken, echoedTaxConfiguration, expected = echoedTaxConfiguration)
        assertStoredProfile(productToken, reducedRates = listOf(CAN_0_CANADIAN_TAX), countryTaxTreatment = null)
    }

    @Test
    fun `editor off rejects new canada treatments but keeps legacy and stored treatments`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(fullyReducedCanada)
        stubProductTaxProfile(CAN_0_CANADIAN_TAX)
        val productToken = canadaUser.createProductToken()
        val fullyReducedTaxConfiguration = TaxConfiguration(canada = fullyReducedCanada)
        productTaxProfileManager.setProductTaxProfile(productToken, fullyReducedTaxConfiguration)
        settingsMutator.writeSingleValue(ENABLE_CANADA_PRODUCT_TAX_TREATMENT_EDITOR_261116, false)

        assertThatThrownBy {
            productTaxProfileManager.setProductTaxProfile(
                productToken,
                TaxConfiguration(canada = allProvincesExemptCanada),
            )
        }.isBadRequest("Canada product tax treatments are not enabled for this brand")
        assertSetAndGet(productToken, fullyReducedTaxConfiguration, expected = fullyReducedTaxConfiguration)
        assertSetAndGet(
            productToken,
            legacyCanadaTaxConfiguration,
            expected = legacyCanadaTaxConfiguration.copy(canada = fullyReducedCanada),
        )
    }

    @Test
    fun `invalid canada treatment is rejected as a bad request`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        val productToken = canadaUser.createProductToken()

        assertThatThrownBy {
            productTaxProfileManager.setProductTaxProfile(productToken, invalidCanadaTaxConfiguration)
        }.isBadRequest(INVALID_CANADA_JURISDICTIONS_MESSAGE)
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductOptionTaxProfileQueries.findAllByProductToken(session, productToken)
                    .mapNotNull { it.productTaxProfile },
            ).isEmpty()
        }
    }

    @Test
    fun `throw error when canada brand is not gst or qst registered`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = false)
        val productToken = canadaUser.createProductToken()

        assertThatThrownBy {
            productTaxProfileManager.setProductTaxProfile(productToken, TaxConfiguration(canada = fullyReducedCanada))
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
    }

    @Test
    fun `re-saving a stored canada treatment still requires gst or qst registration`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(fullyReducedCanada)
        val productToken = canadaUser.createProductToken()
        val fullyReducedTaxConfiguration = TaxConfiguration(canada = fullyReducedCanada)
        productTaxProfileManager.setProductTaxProfile(productToken, fullyReducedTaxConfiguration)
        internalBrandTaxRatesServiceApi.setReducedRates(canadaUser.product.brandToken!!.toToken<BRAND>(), listOf())

        assertThatThrownBy {
            productTaxProfileManager.setProductTaxProfile(productToken, fullyReducedTaxConfiguration)
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
    }

    @Test
    fun `updating a product without tax configuration keeps a stored canada treatment after registration lapses`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(fullyReducedCanada)
        val createdProduct = canadaUser.user.createProduct(canadaUser.product).product!!
        val productToken = createdProduct.token!!.toToken<PRODUCT>()
        val fullyReducedTaxConfiguration = TaxConfiguration(canada = fullyReducedCanada)
        productTaxProfileManager.setProductTaxProfile(productToken, fullyReducedTaxConfiguration)
        internalBrandTaxRatesServiceApi.setReducedRates(canadaUser.product.brandToken!!.toToken<BRAND>(), listOf())

        val updateProductResponse = canadaUser.user.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            updateTaxConfiguration = false,
        )

        assertThat(updateProductResponse.taxConfiguration).isEqualTo(fullyReducedTaxConfiguration)
        assertStoredProfile(
            productToken = productToken,
            reducedRates = listOf(),
            countryTaxTreatment = ProductCountryTaxTreatment(canada = fullyReducedCanada),
        )
    }

    @Test
    fun `reapplying a canada treatment that is not stored still requires gst or qst registration`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = false)
        val productToken = canadaUser.createProductToken()

        assertThatThrownBy {
            productTaxProfileManager.reapplyProductTaxProfile(
                productToken = productToken,
                taxConfiguration = TaxConfiguration(canada = fullyReducedCanada),
            )
        }.isServiceException(ProductValidationException.Type.REDUCED_TAX_RATE_IS_INVALID_FOR_BRAND)
    }

    @Test
    fun `create product with fully reduced canada treatment round trips`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(fullyReducedCanada)
        val taxConfiguration = TaxConfiguration(canada = fullyReducedCanada)

        val createProductResponse = canadaUser.user.createProduct(canadaUser.product, taxConfiguration)

        assertThat(createProductResponse.taxConfiguration).isEqualTo(taxConfiguration)
        assertCanadaTreatmentReadsBack(canadaUser, createProductResponse.product!!.token!!.toToken(), taxConfiguration)
    }

    @Test
    fun `update product with provincially exempt canada treatment round trips`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(allProvincesExemptCanada)
        val taxConfiguration = TaxConfiguration(canada = allProvincesExemptCanada)
        val createdProduct = canadaUser.user.createProduct(canadaUser.product).product!!

        val updateProductResponse = canadaUser.user.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = taxConfiguration,
            updateTaxConfiguration = true,
        )

        assertThat(updateProductResponse.taxConfiguration).isEqualTo(taxConfiguration)
        assertCanadaTreatmentReadsBack(canadaUser, createdProduct.token!!.toToken(), taxConfiguration)
    }

    @Test
    fun `clearing a canada treatment returns a standard product`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        stubCanadaTaxProfile(fullyReducedCanada)
        val taxConfiguration = TaxConfiguration(canada = fullyReducedCanada)
        val createdProduct = canadaUser.user.createProduct(canadaUser.product, taxConfiguration).product!!
        val productToken = createdProduct.token!!.toToken<PRODUCT>()
        assertCanadaTreatmentReadsBack(canadaUser, productToken, taxConfiguration)

        val updateProductResponse = canadaUser.user.updateProduct(
            product = createdProduct.toBrandProductUpdate(),
            taxConfiguration = null,
            updateTaxConfiguration = true,
        )

        assertThat(updateProductResponse.taxConfiguration).isNull()
        assertThat(canadaUser.user.getBrandProductResponse(productToken).productTaxConfigurations)
            .doesNotContainKey(productToken.id)
    }

    @Test
    fun `rejected canada treatment on create leaves a standard product`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        val brandToken = canadaUser.product.brandToken!!.toToken<BRAND>()

        assertThatThrownBy {
            canadaUser.user.createProduct(canadaUser.product, invalidCanadaTaxConfiguration)
        }.isBadRequest(INVALID_CANADA_JURISDICTIONS_MESSAGE)
        val productToken = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findProductTokensByBrandTokenForBrand(session, brandToken).single()
        }
        assertThat(canadaUser.user.getBrandProductResponse(productToken).productTaxConfigurations)
            .doesNotContainKey(productToken.id)
    }

    @Test
    fun `rejected canada treatment on update keeps the product change without the treatment`() {
        val canadaUser = signUpCanadaBrand(gstOrQstRegistered = true)
        val createdProduct = canadaUser.user.createProduct(canadaUser.product).product!!
        val productToken = createdProduct.token!!.toToken<PRODUCT>()

        assertThatThrownBy {
            canadaUser.user.updateProduct(
                product = createdProduct.copy(name = RENAMED_PRODUCT_NAME).toBrandProductUpdate(),
                taxConfiguration = invalidCanadaTaxConfiguration,
                updateTaxConfiguration = true,
            )
        }.isBadRequest(INVALID_CANADA_JURISDICTIONS_MESSAGE)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, productToken).name).isEqualTo(RENAMED_PRODUCT_NAME)
        }
        assertThat(canadaUser.user.getBrandProductResponse(productToken).productTaxConfigurations)
            .doesNotContainKey(productToken.id)
    }

    private data class CanadaBrandUser(val user: BrandUserTester, val product: Product) {
        fun createProductToken(): Token<PRODUCT> = user.createProduct(product).product!!.token!!.toToken()
    }

    private fun signUpCanadaBrand(gstOrQstRegistered: Boolean): CanadaBrandUser {
        val canadaBrand = brandBuilderProvider.get().setBasedIn(Country.CAN).build()
        if (gstOrQstRegistered) {
            internalBrandTaxRatesServiceApi.setReducedRates(
                canadaBrand.token,
                listOf(ProtoReducedTaxRate.CAN_0_CANADIAN_TAX),
            )
        }
        val product = productBuilderProvider.get()
            .addProductOptions(productOptions[0])
            .getDraftProduct(canadaBrand.token.id)
        return CanadaBrandUser(user = brandUserTesterFactory.signUp(canadaBrand), product = product)
    }

    private fun assertSetAndGet(
        productToken: Token<PRODUCT>,
        taxConfiguration: TaxConfiguration,
        expected: TaxConfiguration,
    ) {
        assertThat(productTaxProfileManager.setAndGetProductTaxProfile(productToken, taxConfiguration))
            .isEqualTo(expected)
    }

    private fun assertSetAndReadBack(canadaUser: CanadaBrandUser, taxConfiguration: TaxConfiguration) {
        val productToken = canadaUser.createProductToken()

        assertSetAndGet(productToken, taxConfiguration, expected = taxConfiguration)
        assertCanadaTreatmentReadsBack(canadaUser, productToken, taxConfiguration)
    }

    private fun assertCanadaTreatmentReadsBack(
        canadaUser: CanadaBrandUser,
        productToken: Token<PRODUCT>,
        taxConfiguration: TaxConfiguration,
    ) {
        assertThat(canadaUser.user.getBrandProductResponse(productToken).productTaxConfigurations)
            .isEqualTo(mapOf(productToken.id to taxConfiguration))
        assertStoredProfile(
            productToken = productToken,
            reducedRates = listOf(),
            countryTaxTreatment = ProductCountryTaxTreatment(canada = taxConfiguration.canada),
        )
    }

    private fun provinciallyExemptCanada(provinces: List<String>): CanadaTaxTreatment {
        return CanadaTaxTreatment(
            subNationalOverrides = CanadaSubNationalOverrides(
                overrides = provinces.associateWith { SubNationalTaxOverride(type = EXEMPT) },
            ),
        )
    }

    private fun assertStoredProfile(
        productToken: Token<PRODUCT>,
        reducedRates: List<ReducedTaxRate>,
        countryTaxTreatment: ProductCountryTaxTreatment?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxProfiles = ProductOptionTaxProfileQueries.findAllByProductToken(session, productToken)
                .map { it.productTaxProfile!! }
            assertThat(dbProductTaxProfiles).isNotEmpty().allSatisfy { dbProductTaxProfile ->
                assertThat(dbProductTaxProfile.reducedRates).containsExactlyInAnyOrderElementsOf(reducedRates)
                assertThat(dbProductTaxProfile.countryTaxTreatment).isEqualTo(countryTaxTreatment)
            }
        }
    }

    private fun stubCanadaTaxProfile(canada: CanadaTaxTreatment) {
        val countryTaxTreatment = ProductCountryTaxTreatment(canada = canada)
        val hash = HashCode.fromBytes(ReducedTaxRate.hashReducedTaxRates(listOf(), countryTaxTreatment)).toString()
        internalProductTaxProfilesServiceApi.responses[hash] = InternalGetProductTaxProfileResponse(
            reducedRatesHash = hash,
            reducedRates = listOf(),
            countryTaxTreatment = countryTaxTreatment,
        )
    }

    private fun stubProductTaxProfile(vararg reducedRates: ReducedTaxRate) {
        val rates = reducedRates.toList()
        val hash = HashCode.fromBytes(ReducedTaxRate.hashReducedTaxRates(rates)).toString()
        internalProductTaxProfilesServiceApi.responses[hash] = InternalGetProductTaxProfileResponse(
            reducedRatesHash = hash,
            reducedRates = rates.map { ProtoReducedTaxRate.valueOf(it.name) },
        )
    }
}
