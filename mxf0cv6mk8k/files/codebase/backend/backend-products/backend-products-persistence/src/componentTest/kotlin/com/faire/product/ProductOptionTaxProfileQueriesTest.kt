package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductOptionTaxProfile
import com.faire.common.ProductTaxProfileData
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.CanadaSubNationalOverrides
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.taxonomy.DbTaxonomyType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.google.common.hash.HashCode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class ProductOptionTaxProfileQueriesTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(SingleEventConsumerModule.create<BackendProductOptionTaxProfileEventConsumer>())
        .withEntities(
            DbBrand::class,
            DbBackendProduct::class,
            DbBackendProductOption::class,
            DbBackendProductOptionTaxProfile::class,
            DbProductTaxProfile::class,
            DbProductTaxProfileEntry::class,
            DbTaxonomyType::class,
        )
        .addModules(BackendDbInfraTestModule)
        .buildMiskTestModule(ProductOptionTaxProfileQueriesTest::class)

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        productToken = serviceEventFixture.createProduct(brandToken = brandToken).token
    }

    @Test
    fun `find tax profiles returns reduced rates and payload only profiles`() {
        val payloadOnlyProfile = ProductTaxProfileData(
            reducedRates = listOf(),
            countryTaxTreatment = ProductCountryTaxTreatment(
                canada = CanadaTaxTreatment(subNationalOverrides = CanadaSubNationalOverrides()),
            ),
        )
        val reducedRateProfile = ProductTaxProfileData(
            reducedRates = listOf(ReducedTaxRate.BEL_0_VAT),
            countryTaxTreatment = null,
        )
        val payloadOnlyOptionToken = createOptionWithProfile(payloadOnlyProfile)
        val reducedRateOptionToken = createOptionWithProfile(reducedRateProfile)
        val standardOptionToken = createOption()

        val taxProfiles = transactor.callReplicaReadOnly { session ->
            ProductOptionTaxProfileQueries.findTaxProfilesByProductOptionTokens(
                session = session,
                productOptionTokens = setOf(payloadOnlyOptionToken, reducedRateOptionToken, standardOptionToken),
            )
        }

        assertThat(taxProfiles).isEqualTo(
            mapOf(
                payloadOnlyOptionToken to payloadOnlyProfile,
                reducedRateOptionToken to reducedRateProfile,
            ),
        )
    }

    private fun createOption(): Token<PRODUCT_OPTION> {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        serviceEventFixture.createProductOption(
            optionToken = productOptionToken,
            productToken = productToken,
            brandToken = brandToken,
        )
        return productOptionToken
    }

    private fun createOptionWithProfile(taxProfile: ProductTaxProfileData): Token<PRODUCT_OPTION> {
        val dbProductTaxProfile = transactor.callPrimary { session ->
            DbProductTaxProfile.create(
                session = session,
                reducedRates = taxProfile.reducedRates,
                countryTaxTreatment = taxProfile.countryTaxTreatment,
            )
        }
        val productOptionToken = createOption()
        serviceEventFixture.createProductOptionTaxProfile(
            optionToken = productOptionToken,
            brandToken = brandToken,
            reducedRatesHash = HashCode.fromBytes(dbProductTaxProfile.reduceRatesSha256Hash).toString(),
        )
        return productOptionToken
    }
}
