package com.faire.product

import com.faire.TestHomeResourceModule
import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.catalogs.products.createProductCertification
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.documents.TestDocumentsModule
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.orders.draft_orders.TestBackendDraftOrdersModule
import com.faire.pdp.BackendProductPageModule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.api.ProductApiV2
import com.faire.product.feedback.submitProductFeedback
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCertificationType
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.RETAGGED_BY_BULK_IMPORT
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.SubmitProductFeedbackRequest
import com.faire.proto.data.SubmitProductFeedbackWrongCategorizationRequest
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.InternationalSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DbBackendProductTaxonomyTypeSourceTable
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.taxonomy.UpdatedProductFeedbackStatusProvider
import com.faire.taxonomy.createTaxonomyType
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandAndRetailerAndAdminTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.impersonate
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

private const val USMCA_FREE_DUTIES_ELIGIBILITY_TEXT = "USMCA compliant & may be eligible for free duties."

/**
 * If your test requires taxonomy setup, please add them to [ProductWithTaxonomyApiTest] instead
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(
    moduleName = "BrandRetailerAdminScenarioModules",
    modules = [
        BackendExclusivityAgreementModule::class,
        BackendProductPageModule::class,
        TestDocumentsModule::class,
        TestBackendDraftOrdersModule::class,
        TestHomeResourceModule::class,
    ],
)
internal class ProductApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(BrandRetailerAdminScenarioModules)
        .build()

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taxonomyTestUtils: TaxonomyTypeTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandAndRetailerAndAdminTestScenarioFactory: BrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var updatedProductFeedbackStatusProvider: UpdatedProductFeedbackStatusProvider

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsProductUpdater: CatalogsProductUpdater

    private lateinit var adminUser: AdminUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(brandAndRetailerAndAdminTestScenarioFactory)
        brand = testScenario.brand
        adminUser = testScenario.adminUserTester
        retailerUser = testScenario.retailerUserTester
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `contains shipmentInfo`() {
        val retailerUserTesterUS = retailerUserTesterFactory.signUp(country = Country.USA.toString())
        val retailerUserTesterUK = retailerUserTesterFactory.signUp(country = Country.GBR.toString())
        val retailerUserTesterCAN = retailerUserTesterFactory.signUp(country = Country.CAN.toString())
        val retailerUserTesterFR = retailerUserTesterFactory.signUp(country = Country.FRA.toString())

        val brandCan = brandBuilderProvider.get()
            .setShipsFrom(Country.CAN.toString())
            .setLeadTimeDays(5L)
            .build()

        val brandDEU = brandBuilderProvider.get()
            .setShipsFrom(Country.DEU.toString())
            .setLeadTimeDays(5L)
            .build()

        val product = productBuilderProvider.get().build(brandCan)
        val productEU = productBuilderProvider.get().build(brandDEU)

        assertThat(retailerUserTesterUS.getImportShipmentInfo(product)).isEqualTo("Import duties apply: Ships from Canada.")
        assertThat(retailerUserTesterUK.getImportShipmentInfo(product)).isEqualTo("Import duties apply: Ships from Canada.")
        assertThat(retailerUserTesterCAN.getImportShipmentInfo(product)).isEqualTo("Ships from Canada")
        assertThat(retailerUserTesterFR.getImportShipmentInfo(productEU)).isEqualTo("Ships from Germany")

        // Add USMCA certifications to test duty-free behavior
        serviceEventFixture.createProductCertification(
            productToken = product.token!!.toToken(),
            certificationType = ProductCertificationType.USMCA,
        )

        assertThat(retailerUserTesterUS.getImportShipmentInfo(product))
            .isEqualTo(USMCA_FREE_DUTIES_ELIGIBILITY_TEXT)
        assertThat(retailerUserTesterUK.getImportShipmentInfo(product)).isEqualTo("Import duties apply: Ships from Canada.")
        assertThat(retailerUserTesterCAN.getImportShipmentInfo(product)).isEqualTo("Ships from Canada")
        assertThat(retailerUserTesterFR.getImportShipmentInfo(productEU)).isEqualTo("Ships from Germany")
    }

    @Test
    @RunJobs
    fun `Product is marked to skipped in review queue after the product type is re-tagged`() {
        adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

        val nValidRecords = 10
        val brand = brandBuilderProvider.get().build()
        val products = List(nValidRecords) { productBuilderProvider.get().build(brand).token!! }
        val taxonomyTypes = List(nValidRecords) { adminUser.createTaxonomyType("TT $it").type }

        val taxonomyTypeTokenByProductToken = mutableMapOf<Token<PRODUCT>, Token<TAXONOMY_TYPE>>()
        for (i in 0 until nValidRecords) {
            taxonomyTypeTokenByProductToken[products[i].toToken()] = taxonomyTypes[i]!!.token!!.toToken()
            adminUser.submitProductFeedback(
                products[i],
                SubmitProductFeedbackRequest(
                    wrongCategorization = SubmitProductFeedbackWrongCategorizationRequest(),
                ),
            )
        }

        val productTokens = products.map { it.toToken<PRODUCT>() }
        transactor.callReplicaReadOnly { session ->
            assertThat(
                productFeedbacksByProductTokensAndStatus(
                    session,
                    productTokens,
                    ProductFeedbackData.Status.PENDING,
                ),
            ).hasSize(
                nValidRecords,
            )
        }

        taxonomyTestUtils.updateProductsTaxonomyType(taxonomyTypeTokenByProductToken)
        catalogsProductUpdater.bulkUpdateProductTaxonomyType(
            brandToken = brand.token!!.toToken(),
            products = taxonomyTypeTokenByProductToken,
        )

        for (i in 0 until nValidRecords) {
            assertThat(adminUser.getRetailerPdpResponseByToken(products[i]).product!!.details!!.taxonomyType!!.name).isEqualTo(
                taxonomyTypes[i]!!.name,
            )
            assertProductTaxonomyTypeStatus(products[i], RETAGGED_BY_BULK_IMPORT)
        }
        transactor.callReplicaReadOnly { session ->
            assertThat(
                productFeedbacksByProductTokensAndStatus(
                    session,
                    productTokens,
                    updatedProductFeedbackStatusProvider.getSkippedStatus(),
                ),
            ).hasSize(
                nValidRecords,
            )
        }
    }

    @Test
    fun `product details contain 'ships from' information`() {
        settingsMutator.writeSingleValue(InternationalSetting.INTERNATIONAL_BUYING_NUDGES_V2, true)

        val retailerUserTesterUS = retailerUserTesterFactory.signUp(country = Country.USA.toString())
        val retailerUserTesterUK = retailerUserTesterFactory.signUp(country = Country.GBR.toString())
        val retailerUserTesterCAN = retailerUserTesterFactory.signUp(country = Country.CAN.toString())
        val retailerUserTesterFR = retailerUserTesterFactory.signUp(country = Country.FRA.toString())

        val brandCan = brandBuilderProvider.get()
            .setShipsFrom(Country.CAN.toString())
            .setLeadTimeDays(5L)
            .build()
        val brandDEU = brandBuilderProvider.get()
            .setShipsFrom(Country.DEU.toString())
            .setLeadTimeDays(5L)
            .build()

        val productCan = productBuilderProvider.get()
            .setName("Product Name")
            .setDescription("Product Description")
            .setLifecycleState(PUBLISHED)
            .build(brandCan)
        val productDeu = productBuilderProvider.get()
            .setName("Product Name")
            .setDescription("Product Description")
            .setLifecycleState(PUBLISHED)
            .build(brandDEU)

        assertThat(retailerUserTesterUS.getImportShipmentInfo(productCan)).isEqualTo("Import duties apply: Ships from Canada.")
        assertThat(retailerUserTesterUK.getImportShipmentInfo(productCan)).isEqualTo("Import duties apply: Ships from Canada.")
        assertThat(retailerUserTesterCAN.getImportShipmentInfo(productCan)).isEqualTo("Ships from Canada")
        assertThat(retailerUserTesterFR.getImportShipmentInfo(productDeu)).isEqualTo("Ships from Germany")

        // Add USMCA certifications to test duty-free behavior
        serviceEventFixture.createProductCertification(
            productToken = productCan.token!!.toToken(),
            certificationType = ProductCertificationType.USMCA,
        )

        assertThat(retailerUserTesterUS.getImportShipmentInfo(productCan))
            .isEqualTo(USMCA_FREE_DUTIES_ELIGIBILITY_TEXT)
        assertThat(retailerUserTesterUK.getImportShipmentInfo(productCan)).isEqualTo("Import duties apply: Ships from Canada.")
        assertThat(retailerUserTesterCAN.getImportShipmentInfo(productCan)).isEqualTo("Ships from Canada")
        assertThat(retailerUserTesterFR.getImportShipmentInfo(productDeu)).isEqualTo("Ships from Germany")
    }

    @Test
    @RunJobs
    fun `published products count`() {
        // create a product with SALES_PAUSED state
        val product = productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).withTimeAtStartOfDay().millis)
            .build(brand)
        val anotherProduct = productBuilderProvider.get().build(brand)

        // Advance clock so product counts are updated via `ActuallyUpdateBrandProductCountsJob`
        clock.advance(10, TimeUnit.MINUTES)
        productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).withTimeAtStartOfDay().millis)
            .build(brand)

        assertThat(retailerUser.getPublishedProductsCount(product)).isEqualTo(3)

        // Advance clock so product counts are updated via `ActuallyUpdateBrandProductCountsJob`
        clock.advance(10, TimeUnit.MINUTES)

        serviceEventFixture.updateProduct(anotherProduct.token!!.toToken()) { event ->
            event.copy(
                lifecycleState = UNPUBLISHED,
            )
        }

        assertThat(retailerUser.getPublishedProductsCount(product)).isEqualTo(2)
    }

    @Test
    @RunJobs
    fun `published products count - for inactive brand`() {
        val brand = brandBuilderProvider.get().setActive(false).build()
        // create a product with SALES_PAUSED state
        val product = productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).withTimeAtStartOfDay().millis)
            .build(brand)
        val anotherProduct = productBuilderProvider.get().build(brand)

        // Advance clock so product counts are updated via `ActuallyUpdateBrandProductCountsJob`
        clock.advance(10, TimeUnit.MINUTES)
        productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).withTimeAtStartOfDay().millis)
            .build(brand)

        assertThat(retailerUser.getPublishedProductsCount(product)).isEqualTo(3)

        // Advance clock so product counts are updated via `ActuallyUpdateBrandProductCountsJob`
        clock.advance(10, TimeUnit.MINUTES)

        serviceEventFixture.updateProduct(anotherProduct.token!!.toToken()) { event ->
            event.copy(
                lifecycleState = UNPUBLISHED,
            )
        }

        assertThat(retailerUser.getPublishedProductsCount(product)).isEqualTo(2)
    }

    // this tests the v1 api which was not moved to catalogs
    @Test
    fun `brand cannot find another brand's product`() {
        val product = productBuilderProvider.get().build(brand)

        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandUser = brandUserTesterFactory.signUp(anotherBrand.token!!)

        assertThatThrownBy {
            // use api to circumvent check for brand users to not call getProduct
            anotherBrandUser.api<ProductApiV2>().getProduct(product.token!!.toToken())
        }.isNotFound()
    }

    // this tests the v1 api which was not moved to catalogs
    @Test
    fun `admin impersonating brand cannot find product owned by another brand not being impersonated`() {
        val product = productBuilderProvider.get().build(brand)

        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandUser = brandUserTesterFactory.signUp(anotherBrand.token!!)
        val impersonatedAnotherBrandUser = adminUserTesterFactory.create().impersonate(anotherBrandUser)

        assertThatThrownBy {
            // use api to circumvent check for brand users to not call getProduct
            impersonatedAnotherBrandUser.api<ProductApiV2>().getProduct(
                product.token!!.toToken(),
            )
        }.isNotFound()
    }

    @Test
    fun `users can get product previews for messenger by product token`() {
        val product1 = productBuilderProvider.get()
            .setName("Fancy Product")
            .setDescription("My Description")
            .setPricesByWholesale(10_00L)
            .build(brand)
        val product2 = productBuilderProvider.get()
            .setName("Fancy Umbrella")
            .setDescription("123")
            .setImages(listOf(Image(url = "https://images.com/1", type = Image.Type.HERO)))
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("color", "red")),
                    wholesalePriceCents = 20_00L,
                    retailPriceCents = 30_00L,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("color", "blue")),
                    wholesalePriceCents = 50_00L,
                    retailPriceCents = 75_00L,
                ),
            )
            .build(brand)

        val productPreviews = brandUser.getProductsPreviewForMessenger(product1.token!!, product2.token!!)

        with(productPreviews.single { it.token == product1.token }) {
            assertThat(name).isEqualTo(product1.name)
            assertThat(description).isEqualTo(product1.description)
            assertThat(bestImage).isEqualTo(BackendProductImageSelector.selectProductImage(product1))
            assertThat(maxOptionWholesalePrice).isEqualTo(FaireMoney(amountCents = 10_00L, currency = "USD"))
            assertThat(unavailable).isFalse()
        }

        with(productPreviews.single { it.token == product2.token }) {
            assertThat(name).isEqualTo(product2.name)
            assertThat(description).isEqualTo(product2.description)
            assertThat(bestImage).isEqualTo(BackendProductImageSelector.selectProductImage(product2))
            assertThat(maxOptionWholesalePrice).isEqualTo(FaireMoney(amountCents = 50_00L, currency = "USD"))
            assertThat(unavailable).isFalse()
        }

        // Retailer can also use this endpoint
        assertThat(retailerUser.getProductsPreviewForMessenger(product1.token!!, product2.token!!)).hasSize(2)
    }

    @Test
    fun `get product previews for messenger returns placeholder for non-published products`() {
        // Create a published product
        val publishedProduct = productBuilderProvider.get()
            .setName("Published Product")
            .setDescription("This product is published")
            .setPricesByWholesale(15_00L)
            .setLifecycleState(PUBLISHED)
            .build(brand)

        // Create a draft product
        val draftProduct = productBuilderProvider.get()
            .setName("Draft Product")
            .setDescription("This product is still a draft")
            .setPricesByWholesale(20_00L)
            .setLifecycleState(DRAFT)
            .build(brand)

        // Create an unpublished product
        val unpublishedProduct = productBuilderProvider.get()
            .setName("Unpublished Product")
            .setDescription("This product was unpublished")
            .setPricesByWholesale(25_00L)
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        val productPreviews = brandUser.getProductsPreviewForMessenger(
            publishedProduct.token!!,
            draftProduct.token!!,
            unpublishedProduct.token!!,
        )

        // Published product should return actual data
        with(productPreviews.single { it.token == publishedProduct.token }) {
            assertThat(name).isEqualTo("Published Product")
            assertThat(description).isEqualTo("This product is published")
            assertThat(maxOptionWholesalePrice).isEqualTo(FaireMoney(amountCents = 15_00L, currency = "USD"))
            assertThat(unavailable).isFalse()
        }

        // Draft product should return placeholder
        with(productPreviews.single { it.token == draftProduct.token }) {
            assertThat(name).isEqualTo("Unavailable product")
            assertThat(description).isEqualTo("This product is no longer available or has been removed.")
            assertThat(bestImage).isNull()
            assertThat(maxOptionWholesalePrice).isNull()
            assertThat(unavailable).isTrue()
        }

        // Unpublished product should return placeholder
        with(productPreviews.single { it.token == unpublishedProduct.token }) {
            assertThat(name).isEqualTo("Unavailable product")
            assertThat(description).isEqualTo("This product is no longer available or has been removed.")
            assertThat(bestImage).isNull()
            assertThat(maxOptionWholesalePrice).isNull()
            assertThat(unavailable).isTrue()
        }
    }

    private fun productFeedbacksByProductTokensAndStatus(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
        status: ProductFeedbackData.Status,
    ): List<DbProductFeedback> {
        return session.createYawnCriteria(DbProductFeedbackTable) { feedbacks ->
            val products = join(feedbacks.product)
            addIn(products.token, productTokens)
            addEq(feedbacks.status, status)
        }.list()
    }

    private fun assertProductTaxonomyTypeStatus(
        productToken: String,
        status: Status?,
    ) {
        transactor.callReplicaReadOnly { session ->
            val productTaxonomyTypeSource = session.createYawnCriteria(DbBackendProductTaxonomyTypeSourceTable) { sources ->
                addEq(sources.productToken, productToken.toToken<PRODUCT>())
            }.uniqueResult()

            if (status == null) {
                assertThat(productTaxonomyTypeSource).isNull()
            } else {
                assertThat(productTaxonomyTypeSource?.status).isEqualTo(status)
            }
        }
    }
}

private fun RetailerUserTester.getImportShipmentInfo(product: Product): String? {
    return this.getRetailerPdpResponseByToken(product.token!!).product!!.purchaseInformation!!.importShipmentInfo
}

private fun RetailerUserTester.getPublishedProductsCount(product: Product): Long? {
    return this.getRetailerPdpResponseByToken(product.token!!).brand!!.publishedProductsCount
}
