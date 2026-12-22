package com.faire.product

import com.faire.TestHomeResourceModule
import com.faire.brand.mid_price_point_xp.ShowroomTestUtils
import com.faire.category.CategoryTestUtils
import com.faire.category.CategoryTreeTestHelper
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.localization.LocaleKey
import com.faire.pdp.BackendProductPageModule
import com.faire.pdp.PdpSetting.DISABLE_PDP_VERTICAL_IMAGE_261014
import com.faire.persistence.Transactor
import com.faire.product.FoodAndBeverageAttributes.ALLERGENS
import com.faire.product.FoodAndBeverageAttributes.DIET
import com.faire.product.FoodAndBeverageAttributes.PRODUCTION
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductsResponse
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole.MAKER_EDITOR
import com.faire.proto.data.UserRole.TAXONOMY_EDITOR
import com.faire.proto.samples.BrandSampleProgram
import com.faire.retailers.BackendRetailersWorkerModule
import com.faire.retailers.admin.unconfirmIdentity
import com.faire.samples.SampleRequestTestUtils
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyQueries
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.taxonomy.createTaxonomyAttributeValues
import com.faire.taxonomy.test_scenarios.FoodAndBeverageAttributesTestScenario
import com.faire.taxonomy.toProductTaxonomyAttributeMultipleValues
import com.faire.taxonomy.updateAttributeAndValueToTaxonomyTypeMappings
import com.faire.taxonomy.updateAttributeAndValuesToTaxonomyTypeMappings
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.AbstractUserTester
import com.faire.users.AdminUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.setLocale
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.TAXONOMY)
@ShareInjectorByModule(
    moduleName = "TaxonomyApiScenarioModules",
    modules = [
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
        BackendRetailersWorkerModule::class,
        TestHomeResourceModule::class,
    ],
)
internal class ProductWithTaxonomyApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(TaxonomyApiScenarioModules)
        .build()

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var showroomTestUtils: ShowroomTestUtils

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productWithTaxonomyApiTestScenarioFactory: ProductWithTaxonomyApiTestScenario.Factory

    @Inject
    private lateinit var sampleRequestTestUtils: SampleRequestTestUtils

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var taxonomyTypeTestUtils: TaxonomyTypeTestUtils

    @Inject
    private lateinit var categoryTreeTestHelper: CategoryTreeTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var adminUser: AdminUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var foodAndBeverageAttributesAndValues: List<TaxonomyAttributeAndValues>

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(productWithTaxonomyApiTestScenarioFactory)
        brand = testScenario.brand
        adminUser = testScenario.adminUser
        retailerUser = testScenario.retailerUser
        brandUser = testScenario.brandUser
        foodAndBeverageAttributesAndValues = testScenario.foodAndBeverageAttributesAndValues
        settingsMutator.writeSingleValue(DISABLE_PDP_VERTICAL_IMAGE_261014, false)
    }

    @Test
    fun `isMidPricePointBrandApparelProduct is true for apparel products from mid price point plus brands`() {
        val midPricePointPlusBrand = buildMidPricePointPlusBrand()

        val nonApparelProductFromMidPricePointPlusBrand = productBuilderProvider.get().build(midPricePointPlusBrand)
        val apparelProductFromMidPricePointPlusBrand = productBuilderProvider.get()
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointPlusBrand)

        val nonApparelProductFromNonMidPricePointPlusBrand = productBuilderProvider.get().build(brand)
        val apparelProductFromNonMidPricePointPlusBrand = productBuilderProvider.get()
            .setTaxonomyType("Dress - Women's")
            .build(brand)

        val productTokenList = listOf(
            nonApparelProductFromNonMidPricePointPlusBrand,
            apparelProductFromNonMidPricePointPlusBrand,
            nonApparelProductFromMidPricePointPlusBrand,
            apparelProductFromMidPricePointPlusBrand,
        ).map { it.token!! }

        for (productToken in productTokenList.dropLast(1)) {
            assertThat(retailerUser.getRetailerPdpResponseByToken(productToken).product!!.purchaseInformation!!.isMidPricePointBrandApparelProduct).isFalse()
        }

        assertThat(retailerUser.getRetailerPdpResponseByToken(productTokenList.last()).product!!.purchaseInformation!!.isMidPricePointBrandApparelProduct).isTrue()
    }

    @Test
    fun `showVerticalImage is always true for apparel products`() {
        val squareImage = Image(
            url = "https://example.com/i1.jpg",
            height = 200L,
            width = 200L,
            type = Image.Type.HERO,
        )
        val verticalImage = Image(
            url = "https://example.com/i1.jpg",
            height = 300L,
            width = 200L,
        )

        val normalNonApparelProductToken = productBuilderProvider.get()
            .setImages(listOf(squareImage, verticalImage))
            .build(brand)
            .token!!

        val normalApparelProductToken = productBuilderProvider.get()
            .setImages(listOf(squareImage, verticalImage))
            .setTaxonomyType("Dress - Women's")
            .build(brand)
            .token!!

        val midPricePointBrand = buildMidPricePointPlusBrand()
        val midPricePointApparelProductToken = productBuilderProvider.get()
            .setTaxonomyType("Dress - Women's")
            .setImages(listOf(squareImage, verticalImage))
            .build(midPricePointBrand)
            .token!!

        assertThat(retailerUser.useVerticalImageryForProduct(normalNonApparelProductToken)).isFalse()
        assertThat(retailerUser.useVerticalImageryForProduct(normalApparelProductToken)).isTrue()
        assertThat(retailerUser.useVerticalImageryForProduct(midPricePointApparelProductToken)).isTrue()
    }

    @Test
    fun `showVerticalImage is populated correctly for MPP+ products`() {
        val squareImage = Image(
            url = "https://example.com/i1.jpg",
            height = 200L,
            width = 200L,
            type = Image.Type.HERO,
        )
        val verticalImage = Image(
            url = "https://example.com/i1.jpg",
            height = 300L,
            width = 200L,
        )
        val midPricePointBrand = buildMidPricePointPlusBrand()

        /**
         * four products:
         * productWithoutImage: product has no image, should not show vertical images
         * productLessThanVerticalImages: product with vertical images less than half should not show vertical images
         * productWithHalfVerticalImages: product with exactly half vertical images should show vertical images
         * productMoreThanHalfVerticalImages: product with more than half vertical images should show vertical images
         */
        val productWithoutImage = productBuilderProvider.get()
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!

        val productLessThanHalfVerticalImages = productBuilderProvider.get()
            .setImages(listOf(squareImage))
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!

        val productWithHalfVerticalImages = productBuilderProvider.get()
            .setImages(listOf(squareImage, verticalImage))
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!

        val productMoreThanHalfVerticalImages = productBuilderProvider.get()
            .setImages(listOf(squareImage, verticalImage, verticalImage))
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!
        assertThat(retailerUser.useVerticalImageryForProduct(productWithoutImage)).isFalse()
        assertThat(retailerUser.useVerticalImageryForProduct(productLessThanHalfVerticalImages)).isFalse()
        assertThat(retailerUser.useVerticalImageryForProduct(productWithHalfVerticalImages)).isTrue()
        assertThat(retailerUser.useVerticalImageryForProduct(productMoreThanHalfVerticalImages)).isTrue()
    }

    @Test
    fun `missing width or height images will be treated as square images`() {
        val missingHeightImage = Image(url = "https://example.com/i1.jpg", width = 200L, type = Image.Type.HERO)
        val missingWidthImage = Image(url = "https://example.com/i1.jpg", height = 300L, type = Image.Type.HERO)
        val noWidthAndHeightImage = Image(url = "https://example.com/i1.jpg", type = Image.Type.HERO)
        val midPricePointBrand = buildMidPricePointPlusBrand()

        val product1 = productBuilderProvider.get()
            .setImages(listOf(missingHeightImage))
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!

        val product2 = productBuilderProvider.get()
            .setImages(listOf(missingWidthImage))
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!

        val product3 = productBuilderProvider.get()
            .setImages(listOf(noWidthAndHeightImage))
            .setTaxonomyType("Dress - Women's")
            .build(midPricePointBrand)
            .token!!

        listOf(product1, product2, product3).forEach {
            assertThat(retailerUser.useVerticalImageryForProduct(it)).isFalse()
        }
    }

    @Test
    fun `face mask taxonomy types generates disclaimer notification`() {
        taxonomyTypeTestUtils.addTaxonomyTypeNameToFaceMaskSetting("Coffee Beans")

        val product1 = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setName("Granular Mask")
            .build(brand)

        val product2 = productBuilderProvider.get()
            .setTaxonomyType("Pillow")
            .setName("Extra Thick Pillow")
            .build(brand)

        with(retailerUser.getDisclaimers(product1.token!!).single()) {
            assertThat(title).isEqualTo("Safety information")
            assertThat(message).isEqualTo("Faire doesn't verify that masks are medical grade.")
            assertThat(helpLink).isNull()
            assertThat(helpText).isNull()
        }

        assertThat(retailerUser.getDisclaimers(product2.token!!)).isEmpty()
    }

    @RunJobs
    @Test
    fun `face mask taxonomy types generates disclaimer notification for french user`() {
        taxonomyTypeTestUtils.addTaxonomyTypeNameToFaceMaskSetting("Coffee Beans")
        retailerUser.setLocale(LocaleKey.FRENCH)

        val product1 = productBuilderProvider.get()
            .setTaxonomyType("Coffee Beans")
            .setName("Granular Mask")
            .build(brand)

        val product2 = productBuilderProvider.get()
            .setTaxonomyType("Pillow")
            .setName("Extra Thick Pillow")
            .build(brand)

        with(retailerUser.getDisclaimers(product1.token!!).single()) {
            assertThat(title).isEqualTo("actionable_alert_notices.mask_safety_notice.title")
            assertThat(message).isEqualTo("actionable_alert_notices.mask_safety_notice.message")
            assertThat(helpLink).isNull()
            assertThat(helpText).isNull()
        }

        assertThat(retailerUser.getDisclaimers(product2.token!!)).isEmpty()
    }

    @Test
    fun `isFoodAndBeverage is populated if product's taxonomy type is in food_drink`() {
        val productWithoutTaxonomyType = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .publishWithoutDefaultTaxonomyType()
            .build(brand)

        val foodAndBeverageProduct = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .setTaxonomyType("Coffee Pods")
            .build(brand)

        val nonFoodAndBeverageProduct = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .setTaxonomyType("Pillowcase")
            .build(brand)

        assertThat(retailerUser.getRetailerPdpResponseByToken(foodAndBeverageProduct.token!!).product!!.isFoodAndBeverage).isTrue()
        assertThat(retailerUser.getRetailerPdpResponseByToken(nonFoodAndBeverageProduct.token!!).product!!.isFoodAndBeverage).isFalse()
        assertThat(retailerUser.getRetailerPdpResponseByToken(productWithoutTaxonomyType.token!!).product!!.isFoodAndBeverage).isFalse()
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `product attribute tags are returned for food and beverage products`() {
        // Create attributes for Apparel
        val (season, seasonValues) = createNonFilterableAttributeAndLinkToEntireCategory(
            name = "Season",
            values = listOf("Fall", "Winter"),
            displayOnProductPage = false,
            displayAsPill = false,
            taxonomyTypeName = "Raincoat - Women's",
        )
        val (careInstructions, careInstructionValues) = createNonFilterableAttributeAndLinkToEntireCategory(
            name = "Care Instructions",
            values = listOf("Machine Wash", "Hand Wash"),
            displayOnProductPage = true,
            displayAsPill = false,
            taxonomyTypeName = "Raincoat - Women's",
        )

        val (contains, containsValues) = foodAndBeverageAttributesAndValues.single { it.attribute!!.name == ALLERGENS }
            .let { it.attribute!! to it.values }
        val (diet, dietValues) = foodAndBeverageAttributesAndValues.single { it.attribute!!.name == DIET }
            .let { it.attribute!! to it.values }
        val (production, productionValues) = foodAndBeverageAttributesAndValues.single { it.attribute!!.name == PRODUCTION }
            .let { it.attribute!! to it.values }

        val foodAndBeverageProduct = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .setTaxonomyType("Coffee Pods")
            .setProductAttributeValues(
                listOf(
                    Pair(contains, containsValues).toProductTaxonomyAttributeMultipleValues(),
                    Pair(diet, dietValues).toProductTaxonomyAttributeMultipleValues(),
                    Pair(production, productionValues.take(1)).toProductTaxonomyAttributeMultipleValues(),
                ),
            )
            .build(brand)

        val apparelProduct = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .setTaxonomyType("Raincoat - Women's")
            .setProductAttributeValues(
                listOf(
                    Pair(season, seasonValues).toProductTaxonomyAttributeMultipleValues(),
                    Pair(careInstructions, careInstructionValues.take(1)).toProductTaxonomyAttributeMultipleValues(),
                ),
            )
            .build(brand)

        val coreProduct = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .setTaxonomyType("Pillowcase")
            .build(brand)

        for (product in listOf(apparelProduct, coreProduct)) {
            with(retailerUser.getRetailerPdpResponseByToken(product.token!!).product!!) {
                assertThat(isFoodAndBeverage).isFalse()
                assertThat(details!!.attributeTags).isEmpty()
            }
        }

        fun RetailerUserTester.getProductAttributeTags(): List<ProductsResponse.ProductAttributeTag> =
            this.getRetailerPdpResponseByToken(foodAndBeverageProduct.token!!).product!!.details!!.attributeTags

        assertThat(retailerUser.getProductAttributeTags())
            .extracting<String> { it.displayName }
            .containsExactlyInAnyOrder("Grass-fed", "Halal", "Vegan", "Vegetarian")

        // Tags are localized
        retailerUser.setLocale(LocaleKey.FRENCH)
        assertThat(retailerUser.getProductAttributeTags())
            .extracting<String> { it.displayName }
            .containsExactlyInAnyOrder("fr:Grass-fed", "fr:Halal", "fr:Vegan", "fr:Vegetarian")
    }

    @Test
    fun `samples program returned properly from product page when logged in`() {
        sampleRequestTestUtils.configureSettings()
        val product = productBuilderProvider.get()
            .setName("Coffee")
            .setTaxonomyType("Coffee Beans")
            .setImages(listOf(Image(url = "https://cdn.faire.com/coffee.jpg", type = Image.Type.HERO)))
            .build(brand)

        with(retailerUser.getProductBrandSampleProgram(product)) {
            assertThat(isSamplesEnabledForSession).isFalse()
            assertThat(isPilotGroup).isFalse()
        }

        // true case
        sampleRequestTestUtils.enableSampleRequestForRetailer(retailerUser)
        sampleRequestTestUtils.enableSampleRequestsForBrand(brandUser)
        with(retailerUser.getProductBrandSampleProgram(product)) {
            assertThat(isSamplesEnabledForSession).isTrue()
            assertThat(isPilotGroup).isTrue()
        }
    }

    @Test
    fun `sample program isPilotGroup is false when the f&b retailer is not part of the pilot group`() {
        val product = productBuilderProvider.get()
            .setName("Coffee")
            .setTaxonomyType("Coffee Beans")
            .setImages(listOf(Image(url = "https://cdn.faire.com/coffee.jpg", type = Image.Type.HERO)))
            .build(brand)

        val foodAndBeverageTreatmentRetailer = sampleRequestTestUtils.createRetailerForSampleV2(
            isFoodAndBeverage = true,
            adminUser = adminUser,
        )
        sampleRequestTestUtils.enableSampleRequestsForBrand(brandUser)
        with(foodAndBeverageTreatmentRetailer.getProductBrandSampleProgram(product)) {
            assertThat(isPilotGroup).isFalse()
            assertThat(isSamplesEnabledForSession).isTrue()
        }
    }

    @Test
    fun `samples program is not returned for logged out users`() {
        sampleRequestTestUtils.configureSettings()
        val loggedOutUser = anonymousUserTesterFactory.create()
        val product = productBuilderProvider.get()
            .setName("Coffee")
            .setTaxonomyType("Coffee Beans")
            .setImages(listOf(Image(url = "https://cdn.faire.com/coffee.jpg", type = Image.Type.HERO)))
            .build(brand)

        sampleRequestTestUtils.enableSampleRequestsForBrand(brandUser)
        assertThat(loggedOutUser.getProductBrandSampleProgram(product).isSamplesEnabledForSession).isFalse()
    }

    @Test
    fun `samples program isn't returned if product is not F&B`() {
        sampleRequestTestUtils.configureSettings()
        val product = productBuilderProvider.get().build(brand)

        sampleRequestTestUtils.enableSampleRequestForRetailer(retailerUser)
        sampleRequestTestUtils.enableSampleRequestsForBrand(brandUser)
        assertThat(retailerUser.getProductBrandSampleProgram(product).isSamplesEnabledForSession).isFalse()
    }

    @Test
    fun `brand sample program banner is populated when retailer is eligible to sample`() {
        sampleRequestTestUtils.configureSettings()
        sampleRequestTestUtils.enableSampleRequestForRetailer(retailerUser)
        sampleRequestTestUtils.enableSampleRequestsForBrand(brandUser)

        val product = productBuilderProvider.get()
            .setName("Coffee")
            .setTaxonomyType("Coffee Beans")
            .setImages(listOf(Image(url = "https://cdn.faire.com/coffee.jpg", type = Image.Type.HERO)))
            .build(brand)

        // Banner is returned as PDP version for enabled retailer
        with(retailerUser.getProductBrandSampleProgram(product)) {
            assertThat(banner!!.title).isEqualTo("Request a free sample")
            assertThat(banner!!.message).isEqualTo("Try ${product.name} before you place an order.")
            assertThat(banner!!.buttonText).isEqualTo("Request a sample")
            assertThat(banner!!.ctaLink).isEqualTo("/sample-with-food-and-beverage")
            assertThat(banner!!.ctaText).isEqualTo("Learn more")
        }

        actionScopedRequestInformationProvider.asMobileClient(appVersion = "23.23.0") {
            with(retailerUser.getProductBrandSampleProgram(product)) {
                assertThat(banner!!.title).isEqualTo("Request a free sample")
                assertThat(banner!!.message).isEqualTo("Try ${product.name} before you place an order.")
                assertThat(banner!!.buttonText).isEqualTo("Request a sample")
                assertThat(banner!!.ctaLink).isEqualTo("https://www.faire.com/support/articles/12284292264475")
                assertThat(banner!!.ctaText).isEqualTo("Learn more")
            }
        }

        // Banner not returned to retailer not eligible for sampling
        adminUser.unconfirmIdentity(retailerUser.retailerToken)
        assertThat(retailerUser.getProductBrandSampleProgram(product).banner).isNull()
        actionScopedRequestInformationProvider.asMobileClient(appVersion = "23.23.0") {
            assertThat(retailerUser.getProductBrandSampleProgram(product).banner).isNull()
        }
    }

    private fun createNonFilterableAttributeAndLinkToEntireCategory(
        name: String,
        values: List<String>,
        displayOnProductPage: Boolean,
        displayAsPill: Boolean,
        taxonomyTypeName: String,
    ): Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>> {
        val (attribute, attributeValues) = adminUser.createTaxonomyAttributeValues(
            attributeName = name,
            attributeValues = values,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            isFilterable = false,
        )
        val taxonomyTypeToken = categoryTreeTestHelper.getTaxonomyTypeTokensMatchingNames(setOf(taxonomyTypeName)).single()
        for (value in attributeValues) {
            adminUser.updateAttributeAndValueToTaxonomyTypeMappings(
                taxonomyTypeTokens = listOf(taxonomyTypeToken),
                attributeToken = attribute.token!!,
                attributeValueToken = value.token,
            )
        }

        return attribute to attributeValues
    }

    private fun buildMidPricePointPlusBrand(): Brand {
        val midPricePointBrand = brandBuilderProvider.get().build()
        showroomTestUtils.makeShowroomBrands(listOf(midPricePointBrand))
        return midPricePointBrand
    }

    private class ProductWithTaxonomyApiTestScenario(
        val brand: Brand,
        val adminUser: AdminUserTester,
        val brandUser: BrandUserTester,
        val retailerUser: RetailerUserTester,
        val foodAndBeverageAttributesAndValues: List<TaxonomyAttributeAndValues>,
    ) : TestScenario {

        @Singleton
        class Factory @Inject private constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val adminUserTesterFactory: AdminUserTester.Factory,
            private val retailerUserTesterFactory: RetailerUserTester.Factory,
            private val categoryTestUtils: CategoryTestUtils,
            private val foodAndBeverageAttributesTestScenarioFactory: FoodAndBeverageAttributesTestScenario.Factory,
            private val transactor: Transactor,
        ) : TestScenarioFactory<ProductWithTaxonomyApiTestScenario>() {

            @RunJobs(optInJobCategories = [TRANSLATIONS])
            override fun create(): ProductWithTaxonomyApiTestScenario {
                val brand = brandBuilderProvider.get().build()
                val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(TAXONOMY_EDITOR, MAKER_EDITOR))
                val brandUser = brandUserTesterFactory.signUp(brand.token!!)
                val retailerUser = retailerUserTesterFactory.signUp()

                categoryTestUtils.createCategoriesForTest()
                val foodAndBeverageAttributesAndValues = composeWith(foodAndBeverageAttributesTestScenarioFactory)
                    .allAttributesAndValues

                val taxonomyTypeToken = transactor.callReplicaReadOnly { session ->
                    TaxonomyQueries.getTypeByNameOrNull(session, "Coffee Pods", LocaleKey.ENGLISH)!!.token
                }

                for (attributeAndValues in foodAndBeverageAttributesAndValues) {
                    adminUser.updateAttributeAndValuesToTaxonomyTypeMappings(
                        taxonomyTypeTokens = listOf(taxonomyTypeToken.id),
                        attributeToken = attributeAndValues.attribute!!.token!!,
                        attributeValueTokens = attributeAndValues.values.map { it.token!! },
                    )
                }

                return ProductWithTaxonomyApiTestScenario(
                    brand,
                    adminUser,
                    brandUser,
                    retailerUser,
                    foodAndBeverageAttributesAndValues,
                )
            }
        }
    }
}

private fun AbstractUserTester.useVerticalImageryForProduct(productToken: String): Boolean? {
    return getRetailerPdpResponseByToken(productToken).product!!.visuals!!.showVerticalImage
}

private fun AbstractUserTester.getProductBrandSampleProgram(product: Product): BrandSampleProgram {
    return getRetailerPdpResponseByToken(product.token!!).product!!.brandSampleProgram!!
}
