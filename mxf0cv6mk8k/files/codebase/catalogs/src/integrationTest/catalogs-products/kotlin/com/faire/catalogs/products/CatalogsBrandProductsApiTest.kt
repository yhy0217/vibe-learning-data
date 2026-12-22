package com.faire.catalogs.products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.admin.createProductsFromUploadedCsv
import com.faire.catalogs.brand.admin.uploadProductCsv
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.internal_product_reviews.updateInternalProductReview
import com.faire.catalogs.products.endpoint.GetBrandProductsAction
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.crm.campaigns.CoreBrandMarketingSetting
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createCategoryTreeHierarchy
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.data.CreateProductsFromUploadedCsvRequest
import com.faire.proto.data.Image
import com.faire.proto.data.InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN
import com.faire.proto.data.InternalProductReview.State.APPROVED
import com.faire.proto.data.InternalProductReview.State.DENIED_SAFETY
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.TaxonomyType
import com.faire.proto.languages.Language
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.TaxonomyTypeEvent
import com.faire.test.RunJobs
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductsApiTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var taxonomyType: TaxonomyTypeEvent
    private lateinit var templateTaxonomyType: TaxonomyTypeEvent

    private val basicRequest = GetBrandProductsRequest(paginationData = RequestPaginationData(pageNumber = 1))

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        taxonomyTypeTestUtils.createTaxonomiesForTest()

        taxonomyType = serviceEventFixture.createTaxonomyType(name = "Joggers - Men's")
        templateTaxonomyType = serviceEventFixture.createTaxonomyType(name = "Coffee Beans")

        serviceEventFixture.createCategoryTreeHierarchy("Men|Joggers - Men's", taxonomyType.token)
    }

    @Test
    @RunJobs
    fun `product can be created with taxonomy type`() {
        brandUser.createProduct(
            productTemplate("Active", PUBLISHED, brand.token).copy(
                taxonomyType = TaxonomyType(
                    token = taxonomyType.token.id,
                ),
            ),
        ).product!!.token

        val uploadedInactiveProduct = brandUser.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(state = BrandProductsFilterRequest.StateCategory.ACTIVE),
            ),
        ).products.single()

        assertThat(uploadedInactiveProduct.taxonomyType?.token).isEqualTo(taxonomyType.token.id)

        // Fetch from the single product endpoint, verify also works
        assertThat(brandUser.getProduct(uploadedInactiveProduct.token!!).taxonomyType?.token)
            .isEqualTo(taxonomyType.token.id)
    }

    @Test
    fun `empty image urls are ignored when creating and updating products`() {
        val product = assertDoesNotThrow {
            brandUser.createProduct(
                productTemplate("Active", PUBLISHED, brand.token).copy(
                    images = listOf(
                        Image(url = "http://i/nf-sp.jpg", type = Image.Type.HERO),
                        Image(url = ""),
                    ),
                ),
            )
        }
        val savedImage = product.product!!.images.single()

        assertThat(brandUser.getProduct(product.product!!.token!!).images).containsExactly(savedImage)

        assertDoesNotThrow {
            brandUser.updateProduct(
                product.product!!.copy(
                    images = listOf(
                        Image(url = "http://i/nf-sp.jpg", type = Image.Type.HERO),
                        Image(url = ""), // Empty URL
                    ),
                ).toBrandProductUpdate(),
            )
        }

        assertThat(brandUser.getProduct(product.product!!.token!!).images).containsExactly(savedImage)
    }

    @Test
    @RunJobs
    fun `draft products can be created with taxonomy type`() {
        brandUser.createProduct(
            productTemplate("Active", DRAFT, brand.token).copy(
                taxonomyType = TaxonomyType(
                    token = taxonomyType.token.id,
                ),
            ),
        ).product!!.token

        val uploadedInactiveProduct = brandUser.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(state = BrandProductsFilterRequest.StateCategory.DRAFT),
            ),
        ).products.single()

        assertThat(uploadedInactiveProduct.taxonomyType?.token).isEqualTo(taxonomyType.token.id)

        // Fetch from the single product endpoint, verify also works
        assertThat(brandUser.getProduct(uploadedInactiveProduct.token!!).taxonomyType?.token)
            .isEqualTo(taxonomyType.token.id)
    }

    @Test
    @RunJobs
    @Disabled("FD-154459 | Migrate ProductCsvService")
    fun `products uploaded have source populated when searching`() {
        val adminUser = adminUserTesterFactory.create()

        val uploadSummary = adminUser.uploadProductCsv(
            brandToken = brandUser.brandToken,
            file = """
                Product Name,Active,Wholesale Price,Retail Price,Case Size
                Vanilla Candle,False,$6.00,$11.99,2
            """.trimIndent()
                .byteInputStream(),
        )
        adminUser.createProductsFromUploadedCsv(
            brandUser.brandToken,
            CreateProductsFromUploadedCsvRequest(fileName = uploadSummary.fileName),
        )

        val uploadedInactiveProduct = brandUser.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(state = BrandProductsFilterRequest.StateCategory.INACTIVE),
            ),
        ).products.single()

        assertThat(uploadedInactiveProduct.createdWith).isEqualTo(Product.CreatedWith.ADMIN_BULK_IMPORT_CSV)

        // Fetch from the single product endpoint, verify also works
        assertThat(brandUser.getProduct(uploadedInactiveProduct.token!!).createdWith)
            .isEqualTo(Product.CreatedWith.ADMIN_BULK_IMPORT_CSV)
    }

    @Test
    fun `brand product search without filters returns product`() {
        brandUser.createProduct(productTemplate("Published", PUBLISHED, brand.token)).product!!

        val brandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }
    }

    @Test
    fun `preorder options are populated`() {
        val mixedProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                listOf(ProductVariation("size", "s")),
                ProductOption.OrderabilityType.PREORDER,
            )
            .addOrderabilityProductOption(
                listOf(ProductVariation("size", "m")),
                ProductOption.OrderabilityType.IMMEDIATE,
            )
            .build(brand)
        assertThat(brandUser.products.single { it.token == mixedProduct.token }.options).hasSize(2)
    }

    // This test is a crude way of ensuring that the query powering this works when ANSI compliance is forced
    // it requires a brandProductFilter to be present and the bulkEditor to be enabled to trigger the right query
    @Test
    fun `brand product search with brand product filters returns product`() {
        val product = brandUser.createProduct(productTemplate("Published", PUBLISHED, brand.token)).product!!

        val brandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.PRODUCT_NAME,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        type = BrandProductFilter.Type.STRING,
                        stringValue = product.name,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }
    }

    @Test
    fun `CUSTOMIZABLE filter with booleanValue true returns only products with an active customization`() {
        val customizableProduct = buildProductWithActiveCustomization()
        val plainProduct = brandUser.createProduct(
            productTemplate("Plain product", PUBLISHED, brand.token),
        ).product!!

        val brandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.CUSTOMIZABLE,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        type = BrandProductFilter.Type.BOOLEAN,
                        booleanValue = true,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)) {
            assertThat(products.map { it.token }).containsExactly(customizableProduct.token)
            assertThat(products.map { it.token }).doesNotContain(plainProduct.token)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }
    }

    @Test
    fun `CUSTOMIZABLE filter with booleanValue false returns only products without an active customization`() {
        val customizableProduct = buildProductWithActiveCustomization()
        val plainProduct = brandUser.createProduct(
            productTemplate("Plain product", PUBLISHED, brand.token),
        ).product!!

        val brandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.CUSTOMIZABLE,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        type = BrandProductFilter.Type.BOOLEAN,
                        booleanValue = false,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)) {
            assertThat(products.map { it.token }).containsExactly(plainProduct.token)
            assertThat(products.map { it.token }).doesNotContain(customizableProduct.token)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }
    }

    private fun buildProductWithActiveCustomization(): Product {
        val customization = ProductCustomization(
            fieldName = "Engraving",
            active = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
        return productBuilderProvider.get()
            .addProductCustomization(customization)
            .build(brand)
    }

    @Test
    @RunJobs
    fun `brand product search with web bridge import job token filter returns matching products`() {
        val webBridgeImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()

        // Create web bridge import job
        serviceEventFixture.createWebBridgeImportJob(
            token = webBridgeImportJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
            lastBatchCompletedAt = null,
        )

        // Create products
        val webBridgeProduct = brandUser.createProduct(
            productTemplate("Web Bridge Product", PUBLISHED, brand.token),
        ).product!!

        val regularProduct = brandUser.createProduct(
            productTemplate("Regular Product", PUBLISHED, brand.token),
        ).product!!

        // Create web bridge import job item linking the product to the job
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken,
            productToken = webBridgeProduct.token!!.toToken(),
            sourceItemId = "source-item-123",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        // Test filtering by web bridge import job token
        val webBridgeRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken.id,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(webBridgeRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(webBridgeProduct.token)
            assertThat(products.first().name).isEqualTo("Web Bridge Product")
        }

        // Test that request without filter returns both products
        val allProductsRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(allProductsRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                webBridgeProduct.token,
                regularProduct.token,
            )
        }
    }

    @Test
    @RunJobs
    fun `brand product search with web bridge import job token and other filters returns matching products`() {
        val webBridgeImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()

        // Create web bridge import job
        serviceEventFixture.createWebBridgeImportJob(
            token = webBridgeImportJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
            lastBatchCompletedAt = null,
        )

        // Create products with web bridge import job token
        val webBridgeJewelryProduct = brandUser.createProduct(
            productTemplate("Web Bridge Jewelry Product", PUBLISHED, brand.token),
        ).product!!

        val webBridgeApparelProduct = brandUser.createProduct(
            productTemplate("Web Bridge Apparel Product", PUBLISHED, brand.token),
        ).product!!

        // Create regular product
        val regularJewelryProduct = brandUser.createProduct(
            productTemplate("Regular Jewelry Product", PUBLISHED, brand.token),
        ).product!!

        // Create web bridge import job items
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken,
            productToken = webBridgeJewelryProduct.token!!.toToken(),
            sourceItemId = "source-jewelry-123",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken,
            productToken = webBridgeApparelProduct.token!!.toToken(),
            sourceItemId = "source-apparel-456",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        // Test filtering by web bridge import job token and text search
        val jewelryWebBridgeRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken.id,
                query = "Jewelry",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(jewelryWebBridgeRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(webBridgeJewelryProduct.token)
            assertThat(products.first().name).isEqualTo("Web Bridge Jewelry Product")
        }

        // Test that text search without web bridge filter returns both jewelry products
        val allJewelryRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Jewelry",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(allJewelryRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                webBridgeJewelryProduct.token,
                regularJewelryProduct.token,
            )
        }
    }

    @Test
    @RunJobs
    fun `brand product search with multiple web bridge import job tokens filter returns matching products from any job`() {
        val webBridgeImportJobToken1 = Token.generate<WEB_BRIDGE_IMPORT_JOB>()
        val webBridgeImportJobToken2 = Token.generate<WEB_BRIDGE_IMPORT_JOB>()

        // Create web bridge import jobs
        serviceEventFixture.createWebBridgeImportJob(
            token = webBridgeImportJobToken1,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
            lastBatchCompletedAt = null,
        )
        serviceEventFixture.createWebBridgeImportJob(
            token = webBridgeImportJobToken2,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
            lastBatchCompletedAt = null,
        )

        // Create products
        val product1FromJob1 = brandUser.createProduct(
            productTemplate("Product from Job 1", PUBLISHED, brand.token),
        ).product!!

        val product2FromJob2 = brandUser.createProduct(
            productTemplate("Product from Job 2", PUBLISHED, brand.token),
        ).product!!

        // Create a regular product (not linked to any web bridge job)
        brandUser.createProduct(
            productTemplate("Regular Product", PUBLISHED, brand.token),
        )

        // Create web bridge import job items linking products to jobs
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken1,
            productToken = product1FromJob1.token!!.toToken(),
            sourceItemId = "source-item-job1",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken2,
            productToken = product2FromJob2.token!!.toToken(),
            sourceItemId = "source-item-job2",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        // Test filtering by multiple web bridge import job tokens (new repeated field)
        val multipleTokensRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobTokens = listOf(webBridgeImportJobToken1.id, webBridgeImportJobToken2.id),
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(multipleTokensRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                product1FromJob1.token,
                product2FromJob2.token,
            )
        }

        // Test backward compatibility - single token still works
        val singleTokenRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken1.id,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(singleTokenRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(product1FromJob1.token)
        }

        // Test merging old and new fields (deduplication)
        val mergedRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken1.id,
                webBridgeImportJobTokens = listOf(webBridgeImportJobToken1.id, webBridgeImportJobToken2.id),
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(mergedRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
        }
    }

    @Test
    fun `other brands and retailers cannot access api`() {
        brandUser.createProduct(productTemplate("Published", PUBLISHED, brand.token))

        val brandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(otherBrand)
        val adminUser = adminUserTesterFactory.create()
        val retailerUser = retailerUserTesterFactory.signUp()
        val editorUser = makerEditorUserTesterFactory.create()

        with(brandUser.getBrandProducts()) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
        }

        with(otherBrandUser.getBrandProducts()) {
            assertThat(products).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
        }

        assertThatThrownBy {
            adminUser.action<GetBrandProductsAction>().getBrandProducts(basicRequest)
        }.isBadRequest("Non impersonator requires BrandToken!")

        var result = adminUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)
        assertThat(result.products).hasSize(1)

        adminUser.impersonate(brand)
        result = adminUser.action<GetBrandProductsAction>().getBrandProducts(basicRequest)
        assertThat(result.products).hasSize(1)

        assertThatThrownBy {
            editorUser.action<GetBrandProductsAction>().getBrandProducts(basicRequest)
        }.isBadRequest("Non impersonator requires BrandToken!")

        result = editorUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)
        assertThat(result.products).hasSize(1)

        assertThatThrownBy {
            retailerUser.action<GetBrandProductsAction>().getBrandProducts(basicRequest)
        }.isUnauthorized()

        assertThatThrownBy {
            retailerUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)
        }.isUnauthorized()
    }

    private fun productTemplate(
        name: String,
        lifecycleState: Product.LifecycleState,
        brandToken: Token<BRAND>,
    ): Product {
        return Product(
            brandToken = brandToken.id,
            name = name,
            lifecycleState = lifecycleState,
            variationMap = ProductVariationMap(),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = listOf(
                ProductOption(
                    lifecycleState = lifecycleState,
                    variations = listOf(),
                    wholesalePriceCents = 100L,
                    retailPriceCents = 200L,
                ),
            ),
            taxonomyType = TaxonomyType(token = templateTaxonomyType.token.id),
        )
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `can override the language when fetching a specific product`() {
        settingsMutator.writeSingleValue(CoreBrandMarketingSetting.ENABLE_LOCALIZED_EMAIL_CAMPAIGN, false)
        val productToken = brandUser.createProduct(
            productTemplate("Yo", PUBLISHED, brand.token),
        ).product!!.token!!

        // current behaviour
        assertThat(
            brandUser.getProduct(
                productToken = productToken,
                overrideLanguage = null,
            ).name,
        ).isEqualTo("Yo")

        // setting off but passing in override language
        assertThat(
            brandUser.getProduct(
                productToken = productToken,
                overrideLanguage = Language.DEU,
            ).name,
        ).isEqualTo("Yo")

        settingsMutator.writeSingleValue(CoreBrandMarketingSetting.ENABLE_LOCALIZED_EMAIL_CAMPAIGN, true)

        // setting on but passing no override
        assertThat(
            brandUser.getProduct(
                productToken = productToken,
                overrideLanguage = null,
            ).name,
        ).isEqualTo("Yo")

        // setting on and passing override
        assertThat(
            brandUser.getProduct(
                productToken = productToken,
                overrideLanguage = Language.DEU,
            ).name,
        ).isEqualTo("de:Yo")
    }

    @Test
    fun `brand cannot find another brand's product`() {
        val product = productBuilderProvider.get().build(brand)

        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandUser = brandUserTesterFactory.signUp(anotherBrand)

        assertThatThrownBy {
            anotherBrandUser.getProductResponse(product.token!!)
        }.isNotFound("Product not found")
    }

    @Test
    fun `admin editing as brand can read products from any brands`() {
        val adminUser = adminUserTesterFactory.create()
        val product = productBuilderProvider.get().build(brand)
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)

        adminUser.editingAsBrand(brand) {
            assertThatNoException().isThrownBy {
                adminUser.getProductResponse(product.token!!.toToken())
                adminUser.getProductResponse(anotherBrandProduct.token!!.toToken())
            }
        }
    }

    @Test
    fun `brand cannot read another brand's product`() {
        val product = productBuilderProvider.get().build(brand)

        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandUser = brandUserTesterFactory.signUp(anotherBrand)

        assertThatThrownBy {
            anotherBrandUser.getProductResponse(product.token!!)
        }.isNotFound("Product not found")
    }

    @Test
    fun `admin impersonating brand cannot find product owned by another brand not being impersonated`() {
        val product = productBuilderProvider.get().build(brand)

        val anotherBrand = brandBuilderProvider.get().build()
        val impersonatedAnotherBrandUser = adminUserTesterFactory.create().impersonate(anotherBrand)

        assertThatThrownBy {
            impersonatedAnotherBrandUser.getProductResponse(product.token!!)
        }.isNotFound("Product not found")
    }

    @Test
    @RunJobs
    fun `products are no longer hidden from brand if internal review end state is changed`() {
        val productToken = productBuilderProvider.get().build(brand).token!!

        // Product is not hidden on the brand portal
        val productResponse = brandUser.getBrandProducts().products.single()
        assertThat(productResponse.token).isEqualTo(productToken)
        assertThat(productResponse.lifecycleState).isEqualTo(PUBLISHED)

        val review = serviceEventFixture.createInternalProductReview(
            productToken = productToken.toToken(),
            state = DENIED_SAFETY,
            resolutionAction = PRODUCT_UNPUBLISHED_AND_HIDDEN,
        )
        productLifecycleStateManager.unpublish(productToken.toToken())

        // Product is hidden on high level view
        assertThat(brandUser.getBrandProducts().products).isEmpty()

        // Now approve the review
        serviceEventFixture.updateInternalProductReview(review.token) { event ->
            event.copy(state = APPROVED)
        }
        productLifecycleStateManager.publish(productToken.toToken())

        // Product is no longer hidden on high level view
        assertThat(brandUser.getBrandProducts().products).hasSize(1)
    }
}
