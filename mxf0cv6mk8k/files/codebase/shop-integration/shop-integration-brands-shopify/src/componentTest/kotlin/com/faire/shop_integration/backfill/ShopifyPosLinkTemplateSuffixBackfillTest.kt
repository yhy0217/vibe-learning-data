package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.castAs
import com.faire.persistence.get
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_TEMPLATE_SUFFIX_SYNC_261202
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductTemplateSuffixClient
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductTemplateSuffixPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHOPIFY_FAILURE_LOG_MESSAGE = "template suffix backfill products that Shopify failed to return"
private const val PRODUCT_ID = 1L
private const val OTHER_SHOP_ID = "other-pos-merchant-id"
private const val PREORDER_TEMPLATE_SUFFIX = "preorder"
private const val EXISTING_TEMPLATE_SUFFIX = "existing"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPosLinkTemplateSuffixBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posProductDbSeeder: PosProductDbSeeder

    @Inject
    private lateinit var templateSuffixPersistor: ShopifyProductTemplateSuffixPersistor

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `saves the suffix of an existing product on a custom template`() {
        pullProductThenSetTemplateSuffix(brandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)

        runWetRun()

        assertThat(findStoredTemplateSuffix(brandsPosTester)).isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `saves the suffix of every product of a link with more than one page of products`() {
        val productIds = (1L..ShopifyGraphQLProductTemplateSuffixClient.MAX_PRODUCT_IDS + 1L).toList()
        for (productId in productIds) {
            seedProduct(brandsPosTester, productId = productId, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        }

        runWetRun()

        val storedTemplateSuffixes = productIds.map { productId ->
            findStoredTemplateSuffix(brandsPosTester, productId = productId)
        }
        assertThat(storedTemplateSuffixes).containsOnly(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `skips products that already have a stored template suffix`() {
        pullProductThenSetTemplateSuffix(brandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        transactor.callPrimary { session ->
            templateSuffixPersistor.saveTemplateSuffix(
                session = session,
                dbPosProduct = PosProductQueries.singleByExternalId(
                    session,
                    brandsPosTester.posLinkId!!,
                    PRODUCT_ID.toString(),
                ),
                templateSuffix = EXISTING_TEMPLATE_SUFFIX,
            )
        }

        runWetRun()

        assertThat(findStoredTemplateSuffix(brandsPosTester)).isEqualTo(StoredTemplateSuffix(EXISTING_TEMPLATE_SUFFIX))
    }

    @Test
    fun `skips brands with the toggle off`() {
        pullProductThenSetTemplateSuffix(brandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_TEMPLATE_SUFFIX_SYNC_261202, false)

        runWetRun()

        assertThat(findStoredTemplateSuffix(brandsPosTester)).isNull()
    }

    @Test
    fun `saves the template suffix of a deleted product`() {
        pullProductThenSetTemplateSuffix(brandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        transactor.callPrimary { session ->
            val dbPosProduct =
                PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, PRODUCT_ID.toString())
            dbPosProduct.deleted = true
            session.update(dbPosProduct)
        }

        runWetRun()

        assertThat(findStoredTemplateSuffix(brandsPosTester)).isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `skips a link Shopify fails for and backfills the other links`() {
        val otherBrandsPosTester = buildOtherBrandsPosTester()
        pullProductThenSetTemplateSuffix(brandsPosTester, otherBrandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        productsGraphQLClient.merchantIdsFailingGetProductTemplateSuffixes += merchantIdOf(brandsPosTester)

        runWetRun()

        assertThat(TestErrorAppender.removeMessagesContaining(SHOPIFY_FAILURE_LOG_MESSAGE)).isTrue()
        assertThat(findStoredTemplateSuffix(brandsPosTester)).isNull()
        assertThat(findStoredTemplateSuffix(otherBrandsPosTester))
            .isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `only backfills the listed links when posLinkTokens is set`() {
        val otherBrandsPosTester = buildOtherBrandsPosTester()
        pullProductThenSetTemplateSuffix(brandsPosTester, otherBrandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)

        backfila.createWetRun<ShopifyPosLinkTemplateSuffixBackfill>(
            parameters = ShopifyPosLinkTemplateSuffixBackfill.Params(posLinkTokens = brandsPosTester.posLinkToken!!.id),
        ).execute()

        assertThat(findStoredTemplateSuffix(brandsPosTester)).isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
        assertThat(findStoredTemplateSuffix(otherBrandsPosTester)).isNull()
    }

    @Test
    fun `a dry run neither calls Shopify nor saves anything`() {
        pullProductThenSetTemplateSuffix(brandsPosTester, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        productsGraphQLClient.merchantIdsFailingGetProductTemplateSuffixes += merchantIdOf(brandsPosTester)

        backfila.createDryRun<ShopifyPosLinkTemplateSuffixBackfill>(parameters = ShopifyPosLinkTemplateSuffixBackfill.Params())
            .execute()

        assertThat(findStoredTemplateSuffix(brandsPosTester)).isNull()
    }

    private fun runWetRun() {
        backfila.createWetRun<ShopifyPosLinkTemplateSuffixBackfill>(parameters = ShopifyPosLinkTemplateSuffixBackfill.Params())
            .execute()
    }

    private fun buildOtherBrandsPosTester(): BrandsPosTester {
        return shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(OTHER_SHOP_ID)
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }

    private fun pullProductThenSetTemplateSuffix(vararg testers: BrandsPosTester, templateSuffix: String?) {
        for (tester in testers) {
            addProduct(tester)
        }
        shopifyIntegrationTester.runPullTasks()
        for (tester in testers) {
            setTemplateSuffix(tester, templateSuffix = templateSuffix)
        }
    }

    private fun seedProduct(tester: BrandsPosTester, productId: Long, templateSuffix: String?) {
        tester.inPosLinkScope {
            shopifyClient.addProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = productId)
                    .copy(templateSuffix = templateSuffix),
            )
        }
        posProductDbSeeder.seed(dbPosLinkId = tester.posLinkId!!, externalId = productId.toString())
    }

    private fun addProduct(tester: BrandsPosTester) {
        tester.inPosLinkScope {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = PRODUCT_ID))
        }
    }

    private fun setTemplateSuffix(tester: BrandsPosTester, templateSuffix: String?) {
        val products = shopifyMerchantDataStores.merchantDataStores.getValue(merchantIdOf(tester)).products
        products[PRODUCT_ID] = products.getValue(PRODUCT_ID).copy(templateSuffix = templateSuffix)
    }

    private fun merchantIdOf(tester: BrandsPosTester): String {
        return posLinkScoping.inTokenScopedContext(tester.posLinkToken!!, useReplica = false) {
            posLinkScoping.posCredentials.merchantId
        }
    }

    private fun findStoredTemplateSuffix(tester: BrandsPosTester, productId: Long = PRODUCT_ID): StoredTemplateSuffix? {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(session, tester.posLinkId!!, productId.toString())
            session.get<DbShopifyPosProductTemplateSuffix>(dbPosProduct.id.castAs())?.let { dbTemplateSuffix ->
                StoredTemplateSuffix(dbTemplateSuffix.templateSuffix)
            }
        }
    }

    private data class StoredTemplateSuffix(val templateSuffix: String?)
}
