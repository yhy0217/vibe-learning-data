package com.faire.catalogs.products.purchasability

import com.faire.brand.updateBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.internal.service.ShopIntegrationCreateProductHelper
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.images.ImagesCdnHostProvider
import com.faire.images.createImage
import com.faire.images.imageUrl
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishName
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.toTaxonomyType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductFirstPurchasableAtTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopIntegrationCreateProductHelper: ShopIntegrationCreateProductHelper

    @Inject
    private lateinit var imagesCdnHostProvider: ImagesCdnHostProvider

    private lateinit var adminUserTester: AdminUserTester

    // Some tests want a product in an active/inactive brand, so create the product in test cases
    private lateinit var productToken: Token<PRODUCT>
    private var currentProductVersion = -1L

    @BeforeEach
    fun setUp() {
        adminUserTester = adminUserTesterFactory.create()
        // We want to assert the logs are monotinically increasing, so start at -1 and assert the first version is 0
        currentProductVersion = -1L
        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
    @Test
    fun `firstPurchasableAt correctly updates with state transition`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val draftProduct: Product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(brand)
        productToken = draftProduct.token!!.toToken()

        draftProduct.assertLifecycleState(Product.LifecycleState.DRAFT)
        assertThat(draftProduct.firstPurchasableAt).isNull()

        val echoedProduct = brandUser.updateProduct(draftProduct).product!!
        echoedProduct.assertLifecycleState(Product.LifecycleState.DRAFT)
        assertThat(echoedProduct.firstPurchasableAt).isNull()

        val publishedProduct = brandUser.updateProduct(
            echoedProduct.copy(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                taxonomyType = serviceEventFixture.getTaxonomyTypeByEnglishName(name = "Coffee Beans").toTaxonomyType(),
                options = echoedProduct.options.map { it.copy(lifecycleState = Product.LifecycleState.PUBLISHED) },
            ),
        ).product!!
        publishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        val initialFirstPurchasableAt = publishedProduct.firstPurchasableAt
        assertThat(initialFirstPurchasableAt).isEqualTo(clock.currentTimeMillis())

        clock.advance(1, TimeUnit.HOURS)

        val unpublishedProduct = brandUser.updateProduct(
            publishedProduct.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED),
        ).product!!
        unpublishedProduct.assertLifecycleState(Product.LifecycleState.UNPUBLISHED)
        assertThat(unpublishedProduct.firstPurchasableAt).isEqualTo(initialFirstPurchasableAt)

        val rePublishedProduct = brandUser.updateProduct(
            unpublishedProduct.copy(lifecycleState = Product.LifecycleState.PUBLISHED),
        ).product!!
        rePublishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        assertThat(rePublishedProduct.firstPurchasableAt).isEqualTo(initialFirstPurchasableAt)

        val salesPausedProduct = brandUser.updateProduct(
            rePublishedProduct.copy(
                options = rePublishedProduct.options.map { option ->
                    option.copy(availableUnits = -1)
                },
            ),
        ).product!!
        salesPausedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED, isSalesPaused = true)
        assertThat(salesPausedProduct.firstPurchasableAt).isEqualTo(initialFirstPurchasableAt)

        val reRePublishedProduct = brandUser.updateProduct(
            salesPausedProduct.copy(
                options = salesPausedProduct.options.map { option ->
                    option.copy(availableUnits = 100)
                },
            ),
        ).product!!
        reRePublishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        assertThat(reRePublishedProduct.firstPurchasableAt).isEqualTo(initialFirstPurchasableAt)
    }

    /**
     * See [LogProductPurchasabilityForBrandJobHandlerTest] for brand activation-related tests
     */
    @Test
    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
    fun `firstPurchasableAt is not set while brand is inactive`() {
        val brand = brandBuilderProvider.get().setActive(false).build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val draftProduct: Product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(brand)
        productToken = draftProduct.token!!.toToken()

        draftProduct.assertLifecycleState(Product.LifecycleState.DRAFT)
        assertThat(draftProduct.firstPurchasableAt).isNull()

        val echoedDraftProduct = brandUser.updateProduct(draftProduct).product!!
        echoedDraftProduct.assertLifecycleState(Product.LifecycleState.DRAFT)
        assertThat(echoedDraftProduct.firstPurchasableAt).isNull()

        val publishedProduct = brandUser.updateProduct(
            echoedDraftProduct.copy(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                options = echoedDraftProduct.options.map { it.copy(lifecycleState = Product.LifecycleState.PUBLISHED) },
                taxonomyType = serviceEventFixture.getTaxonomyTypeByEnglishName("Fake Taxonomy").toTaxonomyType(),
            ),
        ).product!!
        publishedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)

        val initialFirstPurchasableAt = publishedProduct.firstPurchasableAt
        assertThat(initialFirstPurchasableAt).isNull()

        // After activating the brand, the firstPurchasableAt field should be set.
        clock.advance(10, TimeUnit.DAYS)
        serviceEventFixture.updateBrand(brand.token) { event -> event.copy(active = true) }
        assertThat(brandUser.getProduct(productToken).firstPurchasableAt).isEqualTo(clock.currentTimeMillis())
    }

    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
    @Test
    fun `published shop integration product created with zero units stays off sale until stock arrives`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)

        val createdProductToken = createPublishedShopIntegrationProduct(brand.token.id, availableUnits = 0)
        val outOfStockProduct = brandUser.getProduct(createdProductToken)
        outOfStockProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED, isSalesPaused = true)
        assertThat(outOfStockProduct.firstPurchasableAt).isNull()

        clock.advance(1, TimeUnit.DAYS)
        val restockedProduct = brandUser.updateProduct(
            outOfStockProduct.copy(options = outOfStockProduct.options.map { it.copy(availableUnits = 5) }),
        ).product!!
        restockedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        assertThat(restockedProduct.firstPurchasableAt).isEqualTo(clock.currentTimeMillis())
    }

    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.TRANSLATIONS])
    @Test
    fun `published shop integration product created without units is for sale right away`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)

        val createdProductToken = createPublishedShopIntegrationProduct(brand.token.id, availableUnits = null)
        val untrackedProduct = brandUser.getProduct(createdProductToken)
        untrackedProduct.assertLifecycleState(Product.LifecycleState.PUBLISHED)
        assertThat(untrackedProduct.firstPurchasableAt).isEqualTo(clock.currentTimeMillis())
    }

    @RunJobs
    @Test
    fun `dbProduct setForSale updates firstPurchasableAt since the product is PUBLISHED by it`() {
        val brand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(brand)
        val draftProduct: Product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .build(brand)
        productToken = draftProduct.token!!.toToken()

        val forSaleTime = clock.currentDateTime()
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, draftProduct.token!!)
            dbProduct.setPublishedAndForSale(clock.currentDateTime())
            assertThat(dbProduct.firstPurchasableAt).isEqualTo(forSaleTime)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.FOR_SALE)
        }

        clock.advance(1, TimeUnit.DAYS)
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, draftProduct.token!!)
            dbProduct.states.unPublish()
            assertThat(dbProduct.firstPurchasableAt).isEqualTo(forSaleTime)
            assertThat(dbProduct.states.state).isEqualTo(Product.State.NOT_FOR_SALE)
        }
    }

    private fun createPublishedShopIntegrationProduct(brandToken: String, availableUnits: Long?): Token<PRODUCT> {
        val createdProduct = shopIntegrationCreateProductHelper.createProduct(
            InternalCreateProductRequest(
                brandToken = brandToken,
                product = CreateInternalProduct(
                    idempotenceToken = "shop_integration_product",
                    name = "Shop integration product",
                    imageTokens = listOf(
                        serviceEventFixture.createImage(Image(url = imagesCdnHostProvider.imageUrl("product.png"))).token.id,
                    ),
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    taxonomyTypeToken = serviceEventFixture.getTaxonomyTypeByEnglishName(name = "Coffee Beans").token.id,
                    unitMultiplier = 1,
                    minOrderQuantity = 1,
                    variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("color", listOf("red")))),
                    options = listOf(
                        CreateInternalProductOption(
                            idempotenceToken = "shop_integration_option",
                            variations = listOf(InternalProductOption.Variation("color", "red")),
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                            prices = listOf(
                                InternalProductOption.Price(
                                    wholesalePrice = moneyOf(10_00L, currencyCode = "USD"),
                                    retailPrice = moneyOf(20_00L, currencyCode = "USD"),
                                ),
                            ),
                            availableUnits = availableUnits,
                        ),
                    ),
                ),
            ),
        ).product!!
        productToken = createdProduct.token!!.toToken()
        return productToken
    }
}
