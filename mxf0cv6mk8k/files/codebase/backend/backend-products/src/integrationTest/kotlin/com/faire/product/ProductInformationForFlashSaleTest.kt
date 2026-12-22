package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.orders.flash_sales.FlashSaleFlowTestUtils
import com.faire.pdp.BackendProductPageModule
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.FlashSaleSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyQueries
import com.faire.taxonomy.toProductStringAttributeValue
import com.faire.taxonomy.toProductTaxonomyAttributeValues
import com.faire.taxonomy.updateAttributeAndValueToTaxonomyTypeMappings
import com.faire.taxonomy.updateAttributeAndValuesToTaxonomyTypeMappings
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val MENS_SHIRT = "Men's Shirts"

// This test is to verify we are getting the correct information for flash sales
@TagProductArea(ProductArea.FLASH_SALES)
@ShareInjectorByModule(
    moduleName = "ProductInformationScenarioModules",
    modules = [
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
    ],
)
internal class ProductInformationForFlashSaleTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductInformationScenarioModules)
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: ProductInformationTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var flashSaleTestUtils: FlashSaleFlowTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var seasonAttribute: TaxonomyAttribute
    private lateinit var seasonAttributeValues: List<TaxonomyAttributeValue>
    private lateinit var careAttribute: TaxonomyAttribute
    private lateinit var careAttributeValues: List<TaxonomyAttributeValue>
    private lateinit var fabricAttribute: TaxonomyAttribute

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUser
        adminUser = testScenario.taxonomyAdmin

        seasonAttribute = testScenario.seasonAttribute
        seasonAttributeValues = testScenario.seasonValues
        careAttribute = testScenario.careAttribute
        careAttributeValues = testScenario.careValues
        fabricAttribute = testScenario.fabricAttribute

        val attributeToValuesPair = listOf(
            Pair(seasonAttribute, seasonAttributeValues),
            Pair(careAttribute, careAttributeValues),
        )

        val mensShirtTaxonomyType = transactor.callReplicaReadOnly { session ->
            TaxonomyQueries.getTypeByNameOrNull(session, MENS_SHIRT, ENGLISH)!!.token
        }

        for ((attribute, values) in attributeToValuesPair) {
            adminUser.updateAttributeAndValuesToTaxonomyTypeMappings(
                taxonomyTypeTokens = listOf(mensShirtTaxonomyType.id),
                attributeToken = attribute.token!!,
                attributeValueTokens = values.map { it.token!! },

            )
        }
        adminUser.updateAttributeAndValueToTaxonomyTypeMappings(
            taxonomyTypeTokens = listOf(mensShirtTaxonomyType.id),
            attributeToken = fabricAttribute.token!!,
        )
    }

    @Test
    fun `can get product information sections with apparel flash sale`() {
        settingsMutator.writeSingleValue(FlashSaleSetting.FLASH_SALES_ENABLED, true)
        val shirtProduct = productBuilderProvider.get()
            .setProductAttributeValues(
                listOf(
                    (seasonAttribute to seasonAttributeValues.single { it.value_ == ApparelAttributes.SPRING_SUMMER })
                        .toProductTaxonomyAttributeValues(),
                    (careAttribute to careAttributeValues.single { it.value_ == ApparelAttributes.MACHINE_WASH })
                        .toProductTaxonomyAttributeValues(),
                    (fabricAttribute.toProductStringAttributeValue("100% Shirt")),
                ),
            )
            .setTaxonomyType(MENS_SHIRT)
            .setPricesByWholesale(10_00)
            .build(brand)

        val noInfoProduct = productBuilderProvider.get()
            .setTaxonomyType(MENS_SHIRT)
            .setPricesByWholesale(10_00)
            .build(brand)

        val shirtSale = flashSaleTestUtils.createFlashSale(shirtProduct)
        val noInfoSale = flashSaleTestUtils.createFlashSale(noInfoProduct)

        assertThat(noInfoSale.items.single().productInformationSections).isEmpty()
        with(shirtSale.items.single().productInformationSections.single()) {
            assertThat(sectionHeader).isEqualTo("Details")
            assertThat(sectionEntries).containsExactlyInAnyOrder(
                "Care Instructions: ${ApparelAttributes.MACHINE_WASH}",
                "Season: ${ApparelAttributes.SPRING_SUMMER}",
                "Fabric: 100% Shirt",
            )
        }
    }
}
