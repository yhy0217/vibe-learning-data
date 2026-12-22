package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.shopify.ShopifyImage
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.GetShopifyImportsRequest
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class GetShopifyImportsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @BeforeEach
    fun setup() {
        shopifyClient.addLocation("location 1")

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `throws error on empty token`() {
        assertThatThrownBy {
            brandsPosTester.directlyCallGetShopifyImportsAction(
                request = GetShopifyImportsRequest(
                    pagination_data = RequestPaginationData(pageNumber = 1L, pageSize = 3L),
                ),
            )
        }.isBadRequestContaining("Missing import token")
    }

    @Test
    fun `throws error on invalid import token`() {
        assertThatThrownBy {
            brandsPosTester.directlyCallGetShopifyImportsAction(
                request = GetShopifyImportsRequest(
                    pagination_data = RequestPaginationData(pageNumber = 1L, pageSize = 3L),
                    import_token = "test",
                ),
            )
        }.isInstanceOf<EntityNotFoundException>().hasMessage("BrandCatalogImport[token=test] not found")
    }

    @Test
    fun `default page number to 1L and default page size to 500L`() {
        createShopifyProduct(productId = 0)
        shopifyIntegrationTester.runPullTasks()
        val importToken = brandsPosTester.createBrandCatalogImport()

        with(
            brandsPosTester.directlyCallGetShopifyImportsAction(
                request = GetShopifyImportsRequest(
                    import_token = importToken.id,
                ),
            ),
        ) {
            assertThat(product_tokens).hasSize(1)
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1L,
                    pageSize = 500L,
                    pageCount = 1L,
                    totalResults = 1L,
                ),
            )
            assertThat(nextRequest).isNull()
        }
    }

    @Test
    fun `results are paginated`() {
        repeat(8) { index -> createShopifyProduct(productId = index.toLong()) }
        shopifyIntegrationTester.runPullTasks()
        val importToken = brandsPosTester.createBrandCatalogImport()

        val expectedNextRequest1 = GetShopifyImportsRequest(
            pagination_data = RequestPaginationData(pageNumber = 2L, pageSize = 3L),
            import_token = importToken.id,
        )
        with(brandsPosTester.getShopifyImports(token = importToken, pageSize = 3L, pageNumber = 1L)) {
            assertThat(product_tokens).hasSize(3)
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1L,
                    pageSize = 3L,
                    pageCount = 3L,
                    totalResults = 8L,
                ),
            )
            assertThat(nextRequest).isEqualTo(expectedNextRequest1)
        }

        val expectedNextRequest2 = GetShopifyImportsRequest(
            pagination_data = RequestPaginationData(pageNumber = 3L, pageSize = 3L),
            import_token = importToken.id,
        )
        with(brandsPosTester.directlyCallGetShopifyImportsAction(expectedNextRequest1)) {
            assertThat(product_tokens).hasSize(3)
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 2L,
                    pageSize = 3L,
                    pageCount = 3L,
                    totalResults = 8L,
                ),
            )
            assertThat(nextRequest).isEqualTo(expectedNextRequest2)
        }

        with(brandsPosTester.directlyCallGetShopifyImportsAction(expectedNextRequest2)) {
            assertThat(product_tokens).hasSize(2)
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 3L,
                    pageSize = 3L,
                    pageCount = 3L,
                    totalResults = 8L,
                ),
            )
            assertThat(nextRequest).isNull()
        }
    }

    @Test
    fun `get product tokens from 3 Shopify imports by BrandCatalogImport token`() {
        createShopifyProduct(productId = 0)
        shopifyIntegrationTester.runPullTasks()
        val importToken1 = brandsPosTester.createBrandCatalogImport()

        repeat(2) { index -> createShopifyProduct(productId = index.toLong() + 1) }
        shopifyIntegrationTester.runPullTasks()
        val importToken2 = brandsPosTester.createBrandCatalogImport()

        shopifyIntegrationTester.runPullTasks()
        val importToken3 = brandsPosTester.createBrandCatalogImport()

        assertProductTokensMapToCorrectImportToken(
            productTokens = brandsPosTester.getShopifyImports(
                token = importToken1,
                pageSize = 5L,
                pageNumber = 1L,
            ).product_tokens.map { it.toToken() },
            importToken = importToken1,
        )

        assertProductTokensMapToCorrectImportToken(
            productTokens = brandsPosTester.getShopifyImports(
                token = importToken2,
                pageSize = 5L,
                pageNumber = 1L,
            ).product_tokens.map { it.toToken() },
            importToken = importToken2,
        )

        assertThat(
            brandsPosTester.getShopifyImports(
                token = importToken3,
                pageSize = 5L,
                pageNumber = 1L,
            ).product_tokens.map { it.toToken<PRODUCT>() },
        ).isEmpty()
    }

    @Test
    fun `can't view imports that don't belong to your brand`() {
        // Create an import belonging to one brand...
        val importToken = brandsPosTester.createBrandCatalogImport()

        // ... and then switch to an unrelated brand.
        val brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("merchant-2").buildBrandTester()

        assertThrows<EntityNotFoundException> {
            brandsPosTester2.directlyCallGetShopifyImportsAction(GetShopifyImportsRequest(import_token = importToken.id))
        }
    }

    private fun BrandsPosTester.createBrandCatalogImport(): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("haha", "hihi"),
        )
        return createBrandCatalogImport(brandCatalogImport).token!!.toToken()
    }

    private fun createShopifyProduct(productId: Long): String {
        return shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = productId, tags = "haha").copy(
                images = listOf(ShopifyImage(id = productId * 10, src = "http://shopify-product-1")),
            ),
        ).id.toString()
    }

    private fun assertProductTokensMapToCorrectImportToken(
        productTokens: List<Token<PRODUCT>>,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    ) {
        return transactor.callPrimary { session ->
            val importIds = session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val faireProductOptions = join(matches.faire_product_option)
                val brandCatalogImports = join(matches.brandCatalogImport)

                addIn(faireProductOptions.productToken, productTokens)

                project(brandCatalogImports.id)
            }.distinct().list()

            // if the product tokens don't map to a single import, then it's an error
            assertThat(importIds).hasSize(1)

            val expectedImportId = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            ).id

            assertThat(importIds.single()).isEqualTo(expectedImportId)
        }
    }
}
