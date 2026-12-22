package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.SalesChannelV2MigrationProductImportPreference
import com.faire.shop_integration.SearchPosProductSummary
import com.faire.shop_integration.SearchPosProductVariantSummary
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.DO_NOT_PUBLISH
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.PUBLISH
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreference
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Minimum viable integration coverage for the two `ProductsToImportForSalesChannelV2Action` ingress
 * points (search and update): request validation, and a happy-path round trip against a brand whose
 * catalog came from a real Shopify pull. The search/preference bookkeeping logic itself (default
 * preferences, setByUser tracking, SKIPPED/PROCESSED exclusion, query/pagination behavior, selectAll,
 * and release-bucket gating) is covered by the PosProductImportPreferenceService component test, which
 * exercises the same service against manually seeded rows far more cheaply than booting the Shopify
 * pull pipeline for every case.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ProductsToImportForSalesChannelV2ActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbPosProductImportPreferenceFactory: DbPosProductImportPreference.Factory

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var shopifyClient: FakeShopifyClient
    private lateinit var shopifyProduct1: ShopifyProduct
    private lateinit var shopifyProduct2: ShopifyProduct
    private lateinit var invalidProduct: ShopifyProduct
    private lateinit var expectedShopifyProduct1: SearchPosProductSummary
    private lateinit var expectedShopifyProduct2: SearchPosProductSummary
    private lateinit var expectedInvalidProduct: SearchPosProductSummary
    private lateinit var importableProducts: List<ShopifyProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        shopifyClient = brandsPosTester.getShopifyClient()

        // This is not required to setup the test, but it makes the test more resilient.
        // It makes the id for DbPosImage and DbPosProductImage to not be the same for each Shopify product.
        transactor.callPrimary { session ->
            DbPosImageV2.Factory.create(
                session,
                externalUrl = "http://example.com/any",
                sourceUrl = null,
                status = DbPosImageV2.Status.READY,
                externalId = "123",
            )
        }

        shopifyProduct1 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 0, numberOfVariants = 1))
        expectedShopifyProduct1 = shopifyProduct1.toSearchPosProductSummary()

        shopifyProduct2 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2))
        expectedShopifyProduct2 = shopifyProduct2.toSearchPosProductSummary()

        invalidProduct = shopifyClient.addProduct(TestShopifyProducts.buildShopifyProductWithConditions(id = 3, productImageMissing = true))
        expectedInvalidProduct = invalidProduct.toSearchPosProductSummary()

        // Archived
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 4).copy(status = ShopifyProduct.Status.archived))
        // Draft
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 5).copy(status = ShopifyProduct.Status.draft))

        taskRunner.runTask<ShopifyProductPullerTask>()

        importableProducts = listOf(shopifyProduct1, shopifyProduct2, invalidProduct)
    }

    @Test
    fun `search endpoint returns products and preferences for a brand with a real shopify pull`() {
        val expectedProducts = listOf(expectedShopifyProduct1, expectedShopifyProduct2, expectedInvalidProduct)

        markProductPreferencesAs(
            externalIds = setOf(shopifyProduct1.id.toString()),
            importToFaire = false,
        )

        with(brandsPosTester.searchPosProductsForSalesChannelV2()) {
            assertThat(products).containsExactlyElementsOf(expectedProducts)

            assertThatPreferencesMatch(
                expectedImportPreferences = listOf(
                    SalesChannelV2MigrationProductImportPreference(
                        externalId = shopifyProduct1.id!!.toString(),
                        importToFaire = false,
                        setByUser = true,
                    ),
                    SalesChannelV2MigrationProductImportPreference(
                        externalId = shopifyProduct2.id!!.toString(),
                        importToFaire = true,
                        setByUser = false,
                    ),
                    SalesChannelV2MigrationProductImportPreference(
                        externalId = invalidProduct.id!!.toString(),
                        importToFaire = true,
                        setByUser = false,
                    ),
                ),
                expectedTotalProductsToImportCount = importableProducts.size - 1,
                expectedTotalProductsNotToImportCount = 1,
                productImportPreferences = productImportPreferences,
                totalProductsToImport = totalProductsToImport,
                totalProductsNotToImport = totalProductsNotToImport,
            )
        }
    }

    private fun assertThatPreferencesMatch(
        expectedImportPreferences: List<SalesChannelV2MigrationProductImportPreference>,
        expectedTotalProductsToImportCount: Int,
        expectedTotalProductsNotToImportCount: Long,
        productImportPreferences: List<SalesChannelV2MigrationProductImportPreference>,
        totalProductsToImport: Long?,
        totalProductsNotToImport: Long?,
    ) {
        assertThat(productImportPreferences).hasSize(expectedImportPreferences.size)
        assertThat(productImportPreferences).containsExactlyInAnyOrderElementsOf(expectedImportPreferences)

        assertThat(totalProductsToImport).isEqualTo(expectedTotalProductsToImportCount.toLong())
        assertThat(totalProductsNotToImport).isEqualTo(expectedTotalProductsNotToImportCount)
    }

    private fun markProductPreferencesAs(
        externalIds: Set<String>,
        importToFaire: Boolean,
    ) {
        transactor.callPrimary { session ->
            val dbPosProducts = PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalIds = externalIds,
            )

            dbPosProducts.map { dbPosProduct ->
                dbPosProductImportPreferenceFactory.create(
                    session = session,
                    posLinkId = brandsPosTester.posLinkId!!,
                    dbPosProduct = dbPosProduct,
                    importToFaire = importToFaire,
                    state = PosProductImportPreferenceState.REQUESTED,
                    setByUser = true,
                )
            }
        }
    }

    @Test
    fun `update endpoint stores and overwrites preference info for a brand with a real shopify pull`() {
        updatePreferenceStateViaEndpointAs(
            externalIds = setOf(shopifyProduct1.id.toString()),
            importToFaire = false,
        )

        assertThatInDbPreferenceAndStateMatch(
            expectedImportPreferences = mapOf(
                shopifyProduct1.id!!.toString() to false,
            ),
        )

        updatePreferenceStateViaEndpointAs(
            externalIds = setOf(shopifyProduct1.id.toString()),
            importToFaire = true,
        )

        assertThatInDbPreferenceAndStateMatch(
            expectedImportPreferences = mapOf(
                shopifyProduct1.id!!.toString() to true,
            ),
        )
    }

    @Test
    fun `throws when neither selectAll param nor list of externalIds are provided`() {
        assertThatThrownBy {
            brandsPosTester.updateProductsToImportForSalesChannelV2(
                request = UpdateProductsToImportForSalesChannelV2Request(
                    productImportPreference = DO_NOT_PUBLISH,
                    externalIds = listOf(),
                ),
            )
        }.isBadRequest("Either selectAll must be true or externalIds must be provided.")
    }

    @Test
    fun `throws when productImportPreference is not provided`() {
        assertThatThrownBy {
            brandsPosTester.updateProductsToImportForSalesChannelV2(
                request = UpdateProductsToImportForSalesChannelV2Request(
                    externalIds = listOf(
                        shopifyProduct1.id!!.toString(),
                    ),
                ),
            )
        }.isBadRequest("The productImportPreference [PUBLISH or DO_NOT_PUBLISH] must be provided.")
    }

    private fun updatePreferenceStateViaEndpointAs(
        externalIds: Set<String>,
        importToFaire: Boolean,
    ) {
        brandsPosTester.updateProductsToImportForSalesChannelV2(
            request = UpdateProductsToImportForSalesChannelV2Request(
                productImportPreference = if (importToFaire) PUBLISH else DO_NOT_PUBLISH,
                externalIds = externalIds.toList(),
            ),
        )
    }

    private fun assertThatInDbPreferenceAndStateMatch(
        expectedImportPreferences: Map<String, Boolean>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbImportPreferences = PosProductImportPreferenceQueries.findAllByPosProductExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                posProductExternalIds = expectedImportPreferences.keys,
            )

            assertThat(dbImportPreferences).hasSize(expectedImportPreferences.size)
            expectedImportPreferences.map { expectedImportPreference ->
                val dbImportPreference =
                    dbImportPreferences.firstOrNull { it.posProductExternalId == expectedImportPreference.key }!!
                assertThat(dbImportPreference.importToFaire).isEqualTo(expectedImportPreference.value)
                assertThat(dbImportPreference.setByUser).isTrue()
                assertThat(dbImportPreference.state).isEqualTo(PosProductImportPreferenceState.REQUESTED)
            }
        }
    }

    private fun ShopifyProduct.toSearchPosProductSummary(): SearchPosProductSummary {
        return SearchPosProductSummary(
            externalId = id?.toString(),
            name = title,
            imageUrl = images.firstOrNull()?.src,
            variants = variants.map { variant ->
                SearchPosProductVariantSummary(
                    externalId = variant.id!!.toString(),
                    name = variant.title,
                    sku = variant.sku,
                )
            },
        )
    }
}
