package com.faire.catalogs.products

import com.faire.badges.BadgeTestUtils
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.endpoint.GetBrandProductsAction
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceIndexedDataLoader
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.badges.Badge
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductsApiIndexedDataLoaderBestsellerTest {
    // Create inline module to override the SearchDataLoader binding
    private val indexedOnlyDataLoaderModule = object : KAbstractModule() {
        override fun configure() {
            // Use LinkedBindingBuilder.toInstance() to override the existing binding
            binder().bind(BrandProductsSearchService.SearchDataLoader::class.java)
                .toProvider(object : Provider<BrandProductsSearchService.SearchDataLoader> {
                    @Inject
                    private lateinit var indexedDataLoader: CatalogsBrandProductsSearchServiceIndexedDataLoader

                    override fun get(): BrandProductsSearchService.SearchDataLoader {
                        return indexedDataLoader
                    }
                })
                .asEagerSingleton()
        }
    }

    @MiskTestModule
    private val module = Modules.override(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    ).with(
        indexedOnlyDataLoaderModule,
        FakeAmazonDynamoDbModule(useRealDynamo = false),
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var badgeTestUtils: BadgeTestUtils

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var taxonomyType: TaxonomyType
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        adminUser = adminUserTesterFactory.create()

        val taxonomyTypeEvent = adminUser.createTaxonomyType("Test Category")
        taxonomyType = TaxonomyType(token = taxonomyTypeEvent.token)
    }

    @Test
    @RunJobs
    fun `indexed data loader handles brand bestseller filter correctly`() {
        val bestsellerProduct1 = brandUser.createProduct(
            productTemplate("Bestseller Product 1", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val bestsellerProduct2 = brandUser.createProduct(
            productTemplate("Bestseller Product 2", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val regularProduct1 = brandUser.createProduct(
            productTemplate("Regular Product 1", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val regularProduct2 = brandUser.createProduct(
            productTemplate("Regular Product 2", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(
                bestsellerProduct1.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
                bestsellerProduct2.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
            ),
        )

        elasticsearchTestHelper.indexProducts(
            listOf(bestsellerProduct1, bestsellerProduct2, regularProduct1, regularProduct2),
        )

        val bestsellerRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(isBrandBestseller = true),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(bestsellerRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                bestsellerProduct1.token,
                bestsellerProduct2.token,
            )
        }

        val nonBestsellerRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(isBrandBestseller = false),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(nonBestsellerRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                regularProduct1.token,
                regularProduct2.token,
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader combines brand bestseller filter with state filters`() {
        val publishedBestseller = brandUser.createProduct(
            productTemplate("Published Bestseller", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftBestseller = brandUser.createProduct(
            productTemplate("Draft Bestseller", LifecycleState.DRAFT, brand.token),
        ).product!!

        val publishedRegular = brandUser.createProduct(
            productTemplate("Published Regular", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftRegular = brandUser.createProduct(
            productTemplate("Draft Regular", LifecycleState.DRAFT, brand.token),
        ).product!!

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(
                publishedBestseller.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
                draftBestseller.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
            ),
        )

        elasticsearchTestHelper.indexProducts(
            listOf(publishedBestseller, draftBestseller, publishedRegular, draftRegular),
        )

        val publishedBestsellerRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                state = StateCategory.PUBLISHED,
                isBrandBestseller = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(publishedBestsellerRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(publishedBestseller.token)
        }

        val draftBestsellerRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                state = StateCategory.DRAFT,
                isBrandBestseller = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(draftBestsellerRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(draftBestseller.token)
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader combines brand bestseller filter with text search`() {
        val bestsellerJewelry = brandUser.createProduct(
            productTemplate("Jewelry Bestseller Item", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val regularJewelry = brandUser.createProduct(
            productTemplate("Jewelry Regular Item", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val bestsellerApparel = brandUser.createProduct(
            productTemplate("Apparel Bestseller Item", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(
                bestsellerJewelry.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
                bestsellerApparel.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
            ),
        )

        elasticsearchTestHelper.indexProducts(
            listOf(bestsellerJewelry, regularJewelry, bestsellerApparel),
        )

        val jewelryBestsellerRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Jewelry",
                isBrandBestseller = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(jewelryBestsellerRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(bestsellerJewelry.token)
        }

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
                bestsellerJewelry.token,
                regularJewelry.token,
            )
        }
    }

    @Test
    @RunJobs
    fun `filter shows when bestsellers exist in current results`() {
        // Setup: 2 published bestsellers, 2 draft non-bestsellers
        val publishedBestseller1 = brandUser.createProduct(
            productTemplate("Published Bestseller 1", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val publishedBestseller2 = brandUser.createProduct(
            productTemplate("Published Bestseller 2", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftRegular1 = brandUser.createProduct(
            productTemplate("Draft Regular 1", LifecycleState.DRAFT, brand.token),
        ).product!!

        val draftRegular2 = brandUser.createProduct(
            productTemplate("Draft Regular 2", LifecycleState.DRAFT, brand.token),
        ).product!!

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(
                publishedBestseller1.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
                publishedBestseller2.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
            ),
        )

        elasticsearchTestHelper.indexProducts(
            listOf(
                publishedBestseller1,
                publishedBestseller2,
                draftRegular1,
                draftRegular2,
            ),
        )

        // Case 1: No filter → SHOW (bestsellers exist in all results)
        val noFilterRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(noFilterRequest)) {
            assertThat(shouldDisplayBestsellersFilter).isTrue()
            assertThat(paginationData!!.totalResults).isEqualTo(4)
        }

        // Case 2: PUBLISHED filter → SHOW (bestsellers exist in published results)
        val publishedFilterRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                state = StateCategory.PUBLISHED,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(publishedFilterRequest)) {
            assertThat(shouldDisplayBestsellersFilter).isTrue()
            assertThat(paginationData!!.totalResults).isEqualTo(2)
        }

        // Case 3: DRAFT filter → NO SHOW (no bestsellers in draft results)
        val draftFilterRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                state = StateCategory.DRAFT,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(draftFilterRequest)) {
            assertThat(shouldDisplayBestsellersFilter).isFalse()
            assertThat(paginationData!!.totalResults).isEqualTo(2)
        }
    }

    @Test
    @RunJobs
    fun `filter always shows when bestseller filter is applied`() {
        // Setup: 2 published bestsellers, 2 draft non-bestsellers
        val publishedBestseller1 = brandUser.createProduct(
            productTemplate("Published Bestseller 1", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val publishedBestseller2 = brandUser.createProduct(
            productTemplate("Published Bestseller 2", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftRegular1 = brandUser.createProduct(
            productTemplate("Draft Regular 1", LifecycleState.DRAFT, brand.token),
        ).product!!

        val draftRegular2 = brandUser.createProduct(
            productTemplate("Draft Regular 2", LifecycleState.DRAFT, brand.token),
        ).product!!

        badgeTestUtils.putBadgesInDynamoDb(
            mapOf(
                publishedBestseller1.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
                publishedBestseller2.token!!.toToken<PRODUCT>() to listOf(
                    Badge.BadgeType.BRAND_BESTSELLER,
                ),
            ),
        )

        elasticsearchTestHelper.indexProducts(
            listOf(
                publishedBestseller1,
                publishedBestseller2,
                draftRegular1,
                draftRegular2,
            ),
        )

        // Case 1: Bestseller filter alone → SHOW (filter is active)
        val bestsellerOnlyRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                isBrandBestseller = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(bestsellerOnlyRequest)) {
            assertThat(shouldDisplayBestsellersFilter).isTrue()
            assertThat(paginationData!!.totalResults).isEqualTo(2)
        }

        // Case 2: Bestseller + PUBLISHED filter (has matches) → SHOW (filter is active)
        val bestsellerPublishedRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                isBrandBestseller = true,
                state = StateCategory.PUBLISHED,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(bestsellerPublishedRequest)) {
            assertThat(shouldDisplayBestsellersFilter).isTrue()
            assertThat(paginationData!!.totalResults).isEqualTo(2)
        }

        // Case 3: Bestseller + DRAFT filter (no matches) → SHOW (filter is active, even with 0 results)
        val bestsellerDraftRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                isBrandBestseller = true,
                state = StateCategory.DRAFT,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(bestsellerDraftRequest)) {
            assertThat(shouldDisplayBestsellersFilter).isTrue()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
        }
    }

    private fun productTemplate(
        name: String,
        lifecycleState: LifecycleState,
        brandToken: Token<TokenType.BRAND>,
    ): Product {
        return Product(
            brandToken = brandToken.id,
            name = name,
            lifecycleState = lifecycleState,
            variationMap = ProductVariationMap(),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            taxonomyType = taxonomyType,
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = listOf(
                ProductOption(
                    lifecycleState = lifecycleState,
                    variations = listOf(),
                    wholesalePriceCents = 1000L,
                    retailPriceCents = 2000L,
                    brandCode = null,
                ),
            ),
        )
    }
}
