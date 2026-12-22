package com.faire.product

import com.faire.address.GeoConstraints
import com.faire.brand.BackendBrandBulkProductsModule
import com.faire.brand.admin.createProductsFromUploadedCsv
import com.faire.brand.admin.uploadProductCsv
import com.faire.brand.shop_preferences.updateShopPreferences
import com.faire.common.TokenCharGenerators
import com.faire.common.toInputStream
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.external.ExternalMakersApisTestScenario
import com.faire.external.ExternalMakersProductConvertersV2
import com.faire.external.TestBrandExternalModule
import com.faire.external.createProductV2
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Brand
import com.faire.proto.data.CreateProductsFromUploadedCsvRequest
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ShopPreferences
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.taxonomy.getTaxonomyTypes
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.specialized.ExternalApiUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [
        TestBrandExternalModule::class,
        BackendBrandBulkProductsModule::class,
    ],
)
internal class ProductArrangementOnCreationTest {

    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var externalMakersTestScenarioFactory: ExternalMakersApisTestScenario.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taxonomyTypeTestUtils: TaxonomyTypeTestUtils

    @Inject
    private lateinit var externalMakersProductConvertersV2: ExternalMakersProductConvertersV2

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var externalApiUser: ExternalApiUserTester
    private lateinit var retailerUser: RetailerUserTester

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(externalMakersTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        externalApiUser = testScenario.externalApiUser
        retailerUser = retailerUserTesterFactory.signUp()

        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))
        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @Test
    fun `when creating products for the first time, product's maker relative position should be 1`() {
        val response = productBuilderProvider.get()
            .setName("test product")
            .build(brand.token!!.toToken())

        // makerRelativePosition is not directly returned in any API response so we need to query the DB
        transactor.callPrimaryReadOnly { session ->
            val dbRelativePosition =
                ProductRelativePositionQueries.findByProductToken(session, response.token!!.toToken())

            assertThat(dbRelativePosition!!.makerRelativePosition).isEqualTo(1)
        }
    }

    @Test
    fun `when creating multiple products, should order products in reverse for arrangement`() {
        val firstProduct = productBuilderProvider.get()
            .setName("first product")
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brand.token!!.toToken())
        val secondProduct = productBuilderProvider.get()
            .setName("second product")
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brand.token!!.toToken())

        val brandSearchResponse = brandUser.marketplaceArrangement(brand.token!!.toToken())

        assertThat(brandSearchResponse.products).extracting<String?> { it.token }
            .containsExactly(secondProduct.token, firstProduct.token)
    }

    @Test
    fun `external API create product v2, should order products in reverse creation order for arrangement`() {
        val protoProduct1 =
            externalMakersProductConvertersV2.toExternal(
                product = createProductProto(withIdempotenceToken = true),
            )
        val protoProduct2 =
            externalMakersProductConvertersV2.toExternal(
                product = createProductProto(withIdempotenceToken = true),
            )

        /**
         * When creating, sale state should be inferred instead of provided, but the
         * [ExternalMakersProductConvertersV2] requires saleState (or hence state) to be available for conversion.
         * Hence we make the changes here via copy
         */
        val firstProduct = externalApiUser.createProductV2(
            protoProduct1.copy(saleState = null, variants = protoProduct1.variants.map { it.copy(saleState = null) }),
        )
        val secondProduct = externalApiUser.createProductV2(
            protoProduct2.copy(saleState = null, variants = protoProduct1.variants.map { it.copy(saleState = null) }),
        )

        val brandSearchResponse = brandUser.marketplaceArrangement(brand.token!!.toToken())

        assertThat(brandSearchResponse.products).extracting<String?> { it.token }
            .containsExactly(secondProduct.id, firstProduct.id)
    }

    @Test
    @RunJobs
    fun `admin create products from CSV, should order products in reverse order of lines for arrangement`() {
        val adminUser = adminUserTesterFactory.getOrCreateDefault()

        val csvString = """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Image
            Vanilla Candle,True,$6.00,$11.99,2,http://faire-test.com/pic1
            Green Glass,True,$8.00,$17.99,2,http://faire-test.com/pic2
        """.trimIndent()
        val summary = adminUser.uploadProductCsv(brand.token!!, csvString.toInputStream())

        adminUser.createProductsFromUploadedCsv(
            brandToken = brand.token!!,
            request = CreateProductsFromUploadedCsvRequest(fileName = summary.fileName),
        )

        val brandSearchResponse = brandUser.marketplaceArrangement(brand.token!!.toToken())

        assertThat(brandSearchResponse.products).extracting<String?> { it.name }
            .containsExactly("Green Glass", "Vanilla Candle")
    }

    private fun createProductProto(withIdempotenceToken: Boolean = false): Product {
        val taxonomyType = brandUser.getTaxonomyTypes().types.single { it.name == "Coffee Beans" }
        return Product(
            brandToken = brand.token,
            name = "name",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            options = listOf(
                ProductOption(
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(5_000L, CurrencyUnit.USD),
                            retailPrice = moneyOf(10_000L, CurrencyUnit.USD),
                        ),
                    ),
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                    idempotenceToken = if (withIdempotenceToken) TokenCharGenerators.SECURE.generate() else null,
                ),
            ),
            minOrderQuantity = 1,
            unitMultiplier = 1,
            variationMap = ProductVariationMap(),
            images = listOf(
                Image(
                    type = Image.Type.PRODUCT,
                    url = "https://www.pics.com/pic",
                    width = 100L,
                    height = 100L,
                ),
            ),
            idempotenceToken = if (withIdempotenceToken) TokenCharGenerators.SECURE.generate() else null,
            taxonomyType = taxonomyType,
        )
    }
}
