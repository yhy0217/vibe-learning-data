package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.castAs
import com.faire.persistence.get
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductTemplateSuffixClient
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductTemplateSuffixPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_FAILURE_LOG_MESSAGE = "template suffix backfill products that Shopify failed to return"
private const val PRODUCT_EXTERNAL_ID = "1"
private const val PREORDER_TEMPLATE_SUFFIX = "preorder"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyTemplateSuffixBackfillServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfillService: ShopifyTemplateSuffixBackfillService

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var posProductDbSeeder: PosProductDbSeeder

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var templateSuffixPersistor: ShopifyProductTemplateSuffixPersistor

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `saves the suffix of a product on a custom template`() {
        val backfillProduct = seedProduct(
            productExternalId = PRODUCT_EXTERNAL_ID,
            templateSuffix = PREORDER_TEMPLATE_SUFFIX,
        )

        runBackfillService(listOf(backfillProduct))

        assertThat(findStoredTemplateSuffix(backfillProduct))
            .isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `keeps the stored suffix of a product Shopify no longer returns`() {
        val posProductId = posProductDbSeeder.seed(dbPosLinkId = brandsPosTester.posLinkId!!)
        transactor.callPrimary { session ->
            templateSuffixPersistor.saveTemplateSuffix(
                session = session,
                dbPosProduct = session.load(posProductId),
                templateSuffix = PREORDER_TEMPLATE_SUFFIX,
            )
        }
        val backfillProduct = backfillProductFor(posProductId = posProductId, productExternalId = PRODUCT_EXTERNAL_ID)

        runBackfillService(listOf(backfillProduct))

        assertThat(findStoredTemplateSuffix(backfillProduct))
            .isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `saves the template suffix of a deleted product`() {
        val backfillProduct = seedProduct(
            productExternalId = PRODUCT_EXTERNAL_ID,
            templateSuffix = PREORDER_TEMPLATE_SUFFIX,
            deleted = true,
        )

        runBackfillService(listOf(backfillProduct))

        assertThat(findStoredTemplateSuffix(backfillProduct))
            .isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `skips a chunk Shopify fails to return and saves the rest of the link`() {
        val firstChunkSize = ShopifyGraphQLProductTemplateSuffixClient.MAX_PRODUCT_IDS
        val backfillProducts = (1..firstChunkSize + 1).map { id ->
            seedProduct(productExternalId = id.toString(), templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        }
        val firstProductExternalId = backfillProducts.first().productExternalId
        productsGraphQLClient.productExternalIdsFailingGetProductTemplateSuffixes += firstProductExternalId

        runBackfillService(backfillProducts)

        assertThat(TestErrorAppender.removeMessagesContaining(SHOPIFY_FAILURE_LOG_MESSAGE)).isTrue()
        val firstChunkTemplateSuffixes = backfillProducts.take(firstChunkSize).map { backfillProduct ->
            findStoredTemplateSuffix(backfillProduct)
        }
        assertThat(firstChunkTemplateSuffixes).containsOnlyNulls()
        assertThat(findStoredTemplateSuffix(backfillProducts.last()))
            .isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `skips a link that is no longer active without failing`() {
        val backfillProduct = seedProduct(
            productExternalId = PRODUCT_EXTERNAL_ID,
            templateSuffix = PREORDER_TEMPLATE_SUFFIX,
        )

        backfillService.backfillForProductsInPosLink(
            posLinkToken = Token.generate(),
            products = listOf(backfillProduct),
        )

        assertThat(findStoredTemplateSuffix(backfillProduct)).isNull()
    }

    private fun runBackfillService(backfillProducts: List<TemplateSuffixBackfillProduct>) {
        backfillService.backfillForProductsInPosLink(
            posLinkToken = brandsPosTester.posLinkToken!!,
            products = backfillProducts,
        )
    }

    private fun seedProduct(
        productExternalId: String,
        templateSuffix: String?,
        deleted: Boolean = false,
    ): TemplateSuffixBackfillProduct {
        shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = productExternalId.toLong())
                .copy(templateSuffix = templateSuffix),
        )
        val posProductId = posProductDbSeeder.seed(dbPosLinkId = brandsPosTester.posLinkId!!, deleted = deleted)
        return backfillProductFor(posProductId = posProductId, productExternalId = productExternalId)
    }

    private fun backfillProductFor(
        posProductId: Id<DbPosProduct>,
        productExternalId: String,
    ): TemplateSuffixBackfillProduct {
        return TemplateSuffixBackfillProduct(
            posProductId = posProductId,
            productExternalId = productExternalId,
            posLinkId = brandsPosTester.posLinkId!!,
            posLinkToken = brandsPosTester.posLinkToken!!,
        )
    }

    private fun findStoredTemplateSuffix(backfillProduct: TemplateSuffixBackfillProduct): StoredTemplateSuffix? {
        return transactor.callPrimaryReadOnly { session ->
            session.get<DbShopifyPosProductTemplateSuffix>(backfillProduct.posProductId.castAs())
                ?.let { dbTemplateSuffix -> StoredTemplateSuffix(dbTemplateSuffix.templateSuffix) }
        }
    }

    private data class StoredTemplateSuffix(val templateSuffix: String?)
}
