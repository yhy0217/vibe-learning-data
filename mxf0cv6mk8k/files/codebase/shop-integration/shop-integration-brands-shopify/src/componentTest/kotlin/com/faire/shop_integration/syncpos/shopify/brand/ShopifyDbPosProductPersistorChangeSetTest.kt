package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.shop_integration.syncpos.listener.PosSyncEventType.PRODUCT_UPDATED
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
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

private const val PRODUCT_ID = 1L
private const val INITIAL_TAGS = "summer, sale"
private const val UPDATED_TAGS = "sale, preorder"
private const val ADDED_TAG = "preorder"
private const val REMOVED_TAG = "summer"
private const val UPDATED_TITLE = "Preorder Lamp"
private const val UPDATED_DESCRIPTION = "Ships in March"
private const val UPDATED_TEMPLATE_SUFFIX = "preorder-march"
private const val RENAMED_VARIANT_TITLE = "Pre-order Red"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyDbPosProductPersistorChangeSetTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = PRODUCT_ID, tags = INITIAL_TAGS),
        )
        brandsPosTester.runShopifyProductPullTasks()
        posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, PRODUCT_ID.toString()).id
        }
        jobPublisher.clearJobs<PosSyncEventJob>()
    }

    @Test
    fun `GraphQL update records added and removed tags`() {
        val changeSet = persistGraphQLUpdate(shopifyProduct.copy(tags = UPDATED_TAGS))

        assertTagsChange(changeSet)
    }

    @Test
    fun `GraphQL update records a variant name change when its option value is renamed`() {
        val oldVariantTitle = shopifyProduct.variants.single().title

        val changeSet = persistGraphQLUpdate(shopifyProduct.withOptionValue(RENAMED_VARIANT_TITLE))

        val optionChangeSet = changeSet[DbPosProduct::options]!!.updated.values.single()
        assertThat(optionChangeSet[DbPosProductOption::name])
            .isEqualTo(PropertyChange.Scalar(DbPosProductOption::name, oldVariantTitle, RENAMED_VARIANT_TITLE))
    }

    @Test
    fun `GraphQL update records title and description without tag or option entries when only those change`() {
        val changeSet = persistGraphQLUpdate(shopifyProduct.copy(title = UPDATED_TITLE, bodyHtml = UPDATED_DESCRIPTION))

        with(changeSet) {
            assertThat(get(DbPosProduct::name)?.newValue).isEqualTo(UPDATED_TITLE)
            assertThat(get(DbPosProduct::description)?.newValue).isEqualTo(UPDATED_DESCRIPTION)
            assertThat(containsProperty(DbPosProduct::tags_v2)).isFalse()
            assertThat(containsProperty(DbPosProduct::options)).isFalse()
        }
    }

    @Test
    fun `GraphQL update records a template suffix change`() {
        val changeSet = persistGraphQLUpdate(
            updatedProduct = shopifyProduct.copy(templateSuffix = UPDATED_TEMPLATE_SUFFIX),
            saveTemplateSuffix = true,
        )

        assertThat(changeSet[DbShopifyPosProductTemplateSuffix::templateSuffix]?.newValue)
            .isEqualTo(UPDATED_TEMPLATE_SUFFIX)
    }

    @Test
    fun `GraphQL update records no template suffix entry when the suffix is unchanged`() {
        val updatedProduct = shopifyProduct.copy(templateSuffix = UPDATED_TEMPLATE_SUFFIX)
        persistGraphQLUpdate(updatedProduct = updatedProduct, saveTemplateSuffix = true)

        val changeSet = persistGraphQLUpdate(updatedProduct = updatedProduct, saveTemplateSuffix = true)

        assertThat(changeSet.containsProperty(DbShopifyPosProductTemplateSuffix::templateSuffix)).isFalse()
    }

    @Test
    fun `REST update records tag and variant name changes`() {
        val changeSet = persistRestUpdate(
            shopifyProduct.copy(
                tags = UPDATED_TAGS,
                variants = shopifyProduct.variants.map { variant -> variant.copy(title = RENAMED_VARIANT_TITLE) },
            ),
        )

        assertTagsChange(changeSet)
        val optionChangeSet = changeSet[DbPosProduct::options]!!.updated.values.single()
        assertThat(optionChangeSet[DbPosProductOption::name]?.newValue).isEqualTo(RENAMED_VARIANT_TITLE)
    }

    private fun persistGraphQLUpdate(updatedProduct: ShopifyProduct, saveTemplateSuffix: Boolean = false): ChangeSet {
        shopifyClient.updateProduct(updatedProduct)
        val graphQLProduct = productsGraphQLClient.getProductById(brandsPosTester.posMerchantId, PRODUCT_ID)
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            shopifyDbPosProductPersistor.updateProductGraphQL(
                session = session,
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                product = graphQLProduct,
                useCompareAtPriceIfMeetsCriteria = false,
                useVariantPriceForShopCurrency = false,
                shouldUndeleteProduct = false,
                saveTemplateSuffix = saveTemplateSuffix,
            )
        }
        return takeProductUpdatedChangeSet()
    }

    private fun persistRestUpdate(updatedProduct: ShopifyProduct): ChangeSet {
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            shopifyDbPosProductPersistor.updateProduct(
                session = session,
                dbPosLink = dbPosProduct.pos_link,
                dbPosProduct = dbPosProduct,
                shopifyProduct = updatedProduct,
                useCompareAtPriceIfMeetsCriteria = false,
                shouldUndeleteProduct = false,
            )
        }
        return takeProductUpdatedChangeSet()
    }

    private fun takeProductUpdatedChangeSet(): ChangeSet {
        val event = jobPublisher.takePublishedJobs<PosSyncEventJob>()
            .map { it.posSyncEvent }
            .single { it.eventType == PRODUCT_UPDATED && it.posProductId == posProductId }
        return event.changeSet!!
    }

    private fun assertTagsChange(changeSet: ChangeSet) {
        with(changeSet[DbPosProduct::tags_v2]!!) {
            assertThat(added).containsExactly(ADDED_TAG)
            assertThat(removed).containsExactly(REMOVED_TAG)
        }
    }

    private fun ShopifyProduct.withOptionValue(value: String): ShopifyProduct {
        return copy(
            variants = variants.map { variant -> variant.copy(option1 = value) },
            options = options.map { option -> option.copy(values = listOf(value)) },
        )
    }
}
