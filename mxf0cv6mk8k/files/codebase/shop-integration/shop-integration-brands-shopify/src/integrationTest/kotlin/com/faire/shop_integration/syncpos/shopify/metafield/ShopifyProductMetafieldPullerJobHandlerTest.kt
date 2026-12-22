package com.faire.shop_integration.syncpos.shopify.metafield

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyMetafield
import com.faire.proto.shopify.ShopifyMetafieldAccess
import com.faire.proto.shopify.ShopifyMetafieldAccess.ShopifyMetafieldStorefrontAccess.NONE
import com.faire.proto.shopify.ShopifyMetafieldAccess.ShopifyMetafieldStorefrontAccess.PUBLIC_READ
import com.faire.proto.shopify.ShopifyMetafieldDefinition
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_INCLUDING_METAOBJECTS_REQUEST_LIMIT
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullPageSizeConstants.MINIMUM_SHOPIFY_API_PRODUCTS_PAGE_SIZE_THRESHOLD
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullPageSizeConstants.SHOPIFY_API_PRODUCTS_PAGE_SIZE_DECAY_FACTOR
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.metafield.DbShopifyMetafield.Companion.MULTI_LINE_TEXT_FIELD_METAFIELD_TYPE
import com.faire.shop_integration.syncpos.shopify.metafield.DbShopifyMetafield.Companion.SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE
import com.faire.shop_integration.util.ShopifyTestSetupHelper
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Module
import com.google.inject.Provider
import com.graphql.client.shopify.generated.enums.MetafieldStorefrontAccess
import com.graphql.client.shopify.generated.enums.MetaobjectStorefrontAccess
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyProductMetafieldPullerJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyProductMetafieldPullerJobHandler: ShopifyProductMetafieldPullerJobHandler

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var graphQLKtorClient: FakeGraphQLKtorClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyTestSetupHelper: ShopifyTestSetupHelper

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setup() {
        setupSalesChannelBrand()
    }

    @Test
    fun `fetches metafield for product`() {
        val product = createProductWithMetafield()
        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)
        assertDbShopifyMetafieldAndDefinition(product.metafields)
    }

    @Test
    fun `jobs are enqueued by task ShopifyProductMetafieldPullerTask`() {
        val product = createProductWithMetafield()
        taskRunner.runTask<ShopifyProductMetafieldPullerTask>()
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)
        assertDbShopifyMetafieldAndDefinition(product.metafields)
    }

    @Test
    fun `fetches metafield for product with different types of metafields`() {
        val product = shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "length",
                        namespace = "Shopify",
                        value_ = "{\"value\":83.0,\"unit\":\"INCHES\"}",
                        description = "Length of the product",
                        ownerResource = "PRODUCT",
                        type = "dimension",
                        definition = ShopifyMetafieldDefinition(
                            id = 1,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "length",
                            namespace = "Shopify",
                            name = "Length",
                            ownerType = "PRODUCT",
                            type = "dimension",
                        ),
                    ),
                    ShopifyMetafield(
                        key = "finish",
                        namespace = "Shopify",
                        value_ = "[\"gid://shopify/Metaobject/81511579705\",\"gid://shopify/Metaobject/81511612473\",\"gid://shopify/Metaobject/81511645241\",\"gid://shopify/Metaobject/81511678009\"]",
                        description = "Finsh of the product",
                        ownerResource = "PRODUCT",
                        type = "list.metaobject_reference",
                        definition = ShopifyMetafieldDefinition(
                            id = 2,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "finish",
                            namespace = "Shopify",
                            name = "Finish",
                            ownerType = "PRODUCT",
                            type = "list.metaobject_reference",
                        ),
                    ),
                    ShopifyMetafield(
                        key = "numeric",
                        namespace = "custom",
                        value_ = "123",
                        description = "Numeric metafield",
                        ownerResource = "PRODUCT",
                        type = "number_integer",
                        definition = ShopifyMetafieldDefinition(
                            id = 3,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "numeric",
                            namespace = "custom",
                            name = "Numeric metafield",
                            ownerType = "PRODUCT",
                            type = "number_integer",
                        ),
                    ),
                    ShopifyMetafield(
                        key = "metaobject_field",
                        namespace = "custom",
                        value_ = "gid://shopify/Metaobject/108726354234",
                        description = "Metaobject Field",
                        ownerResource = "PRODUCT",
                        type = "metaobject_reference",
                        definition = ShopifyMetafieldDefinition(
                            id = 4,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "metaobject_field",
                            namespace = "custom",
                            name = "Metaobject Field",
                            ownerType = "PRODUCT",
                            type = "metaobject_reference",
                        ),
                    ),
                    ShopifyMetafield(
                        key = "binding_mount",
                        namespace = "custom",
                        value_ = "test mount",
                        description = "String metafield containing space",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 5,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "binding_mount",
                            namespace = "custom",
                            name = "String Metafield Containing Space",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                    ShopifyMetafield(
                        key = "clock",
                        namespace = "custom",
                        value_ = "A 24-hour clock with a customizable dial to set according to how you spend your day.",
                        description = "Clock",
                        ownerResource = "PRODUCT",
                        type = MULTI_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 6,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "clock",
                            namespace = "custom",
                            name = "Clock",
                            ownerType = "PRODUCT",
                            type = MULTI_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                    ShopifyMetafield(
                        key = "nivodaStockId",
                        namespace = "nivoda",
                        value_ = "15E460695",
                        description = "Nivoda Stock ID",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 7,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "nivodaStockId",
                            namespace = "nivoda",
                            name = "Nivoda Stock ID",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                    ShopifyMetafield(
                        key = "my_datetime",
                        namespace = "custom",
                        value_ = "2025-02-14T16:00:00Z",
                        description = "Datetime metafield",
                        ownerResource = "PRODUCT",
                        type = "datetime",
                        definition = ShopifyMetafieldDefinition(
                            id = 8,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "my_datetime",
                            namespace = "custom",
                            name = "My datetime",
                            ownerType = "PRODUCT",
                            type = "datetime",
                        ),
                    ),
                ),
            ),
        )

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(8)
        assertDbShopifyMetafieldDefinitionCountIs(8)
        assertDbShopifyMetafieldAndDefinition(product.metafields)
    }

    @Test
    fun `fetches metafields for product with multiple metafields`() {
        val product1 = shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "size",
                        namespace = "Shopify",
                        value_ = "Small",
                        description = "Size of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 1,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "size",
                            namespace = "Shopify",
                            name = "Size",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                    ShopifyMetafield(
                        key = "color",
                        namespace = "Shopify",
                        value_ = "red",
                        description = "Color of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 2,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "color",
                            namespace = "Shopify",
                            name = "Color",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                ),
            ),
        )

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(2)
        assertDbShopifyMetafieldDefinitionCountIs(2)
        assertDbShopifyMetafieldAndDefinition(product1.metafields)
    }

    @Test
    fun `metafield definitions shared across products are not duplicated`() {
        val sharedMetafieldDefinition = ShopifyMetafieldDefinition(
            id = 1,
            access = ShopifyMetafieldAccess(
                storefront = PUBLIC_READ,
            ),
            key = "size",
            namespace = "Shopify",
            name = "Size",
            ownerType = "PRODUCT",
            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
        )

        val product1 = shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "size",
                        namespace = "Shopify",
                        value_ = "Small",
                        description = "Size of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = sharedMetafieldDefinition,
                    ),
                    ShopifyMetafield(
                        key = "color",
                        namespace = "Shopify",
                        value_ = "red",
                        description = "Color of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 2,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "color",
                            namespace = "Shopify",
                            name = "Color",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                ),
            ),
        )

        val product2 = shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "size",
                        namespace = "Shopify",
                        value_ = "Small",
                        description = "Size of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = sharedMetafieldDefinition,
                    ),
                    ShopifyMetafield(
                        key = "material",
                        namespace = "Shopify",
                        value_ = "Cotton",
                        description = "Material of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 3,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "material",
                            namespace = "Shopify",
                            name = "Material",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                ),
            ),
        )

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(4)
        assertDbShopifyMetafieldDefinitionCountIs(3)

        assertDbShopifyMetafieldAndDefinition(product1.metafields + product2.metafields)
    }

    @Test
    fun `metafield updated on a product will be synced`() {
        val product = createProductWithMetafield()

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)

        val metafieldToUpdate = product.metafields.first().copy(
            value_ = "Medium",
        )

        shopifyClient.updateProduct(
            product.copy(
                metafields = listOf(
                    metafieldToUpdate,
                ),
            ),
        )

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)

        assertDbShopifyMetafieldAndDefinition(listOf(metafieldToUpdate), expectedMetafieldVersion = 1L)
    }

    @Test
    fun `metaobject is synced on a product`() {
        val product = shopifyTestSetupHelper.createProductWithMetafieldAndMetaobject()

        handleJob(posLinkToken)

        assertDbShopifyMetaobjectCountIs(1)
        assertDbShopifyMetaobjectDefinitionCountIs(1)
        assertDbShopifyMetafieldAndDefinition(product.metafields, expectedMetafieldVersion = 1L)
    }

    @Test
    fun `metaobject update is synced on a product`() {
        val product = shopifyTestSetupHelper.createProductWithMetafieldAndMetaobject()

        handleJob(posLinkToken)

        assertDbShopifyMetaobjectCountIs(1)
        assertDbShopifyMetaobjectDefinitionCountIs(1)
        assertDbShopifyMetafieldAndDefinition(product.metafields, expectedMetafieldVersion = 1L)

        val updatedMetaobject = product.metafields.single().reference!!.copy(
            name = "Updated Metaobject",
        )
        val updatedMetafield = product.metafields.single().copy(
            reference = updatedMetaobject,
        )

        shopifyClient.updateProduct(
            product.copy(
                metafields = listOf(updatedMetafield),
            ),
        )

        handleJob(posLinkToken)

        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)

        assertDbShopifyMetafieldAndDefinition(listOf(updatedMetafield), expectedMetafieldVersion = 2L)
    }

    @Test
    fun `metaobjects updates are synced on a product`() {
        val product = shopifyTestSetupHelper.createProductWithMetafieldAndMetaobjects()

        handleJob(posLinkToken)

        assertDbShopifyMetaobjectCountIs(2)
        assertDbShopifyMetaobjectDefinitionCountIs(2)
        assertDbShopifyMetafieldAndDefinition(product.metafields, expectedMetafieldVersion = 1L)

        val updatedMetaobjects = product.metafields.single().references.map { metaobject ->
            metaobject.copy(
                name = metaobject.name!! + " Updated",
            )
        }
        val updatedMetafield = product.metafields.single().copy(
            references = updatedMetaobjects,
        )

        shopifyClient.updateProduct(
            product.copy(
                metafields = listOf(updatedMetafield),
            ),
        )

        handleJob(posLinkToken)

        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)

        assertDbShopifyMetafieldAndDefinition(listOf(updatedMetafield), expectedMetafieldVersion = 3L)
    }

    @Test
    fun `metafield definition updated on a product will be synced`() {
        val product = createProductWithMetafield()

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)

        val updatedMetafieldDefinition = product.metafields.single().definition!!.copy(
            access = ShopifyMetafieldAccess(
                storefront = NONE,
            ),
        )
        val updatedMetafield = product.metafields.single().copy(
            definition = updatedMetafieldDefinition,
        )

        shopifyClient.updateProduct(
            product.copy(
                metafields = listOf(updatedMetafield),
            ),
        )

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)

        assertDbShopifyMetafieldAndDefinition(listOf(updatedMetafield), expectedMetafieldDefinitionVersion = 1L)
    }

    @Test
    fun `unchanged metafield entities on a product will not be updated in the db`() {
        val product = createProductWithMetafield()

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)
        assertDbShopifyMetafieldAndDefinition(product.metafields)

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)
        assertDbShopifyMetafieldDefinitionCountIs(1)
        assertDbShopifyMetafieldAndDefinition(product.metafields)
    }

    @Test
    fun `can sync product metafields for products from the past with syncAll=true`() {
        val initialSyncTime = clock.currentDateTime()
        createProductWithMetafield()

        handleJob(posLinkToken)
        assertDbShopifyMetafieldCountIs(1)

        // create a product with metafields in the past and demonstrate it isn't pulled
        val aWeekAgo = initialSyncTime.minusDays(7)
        clock.setNow(aWeekAgo)
        createProductWithMetafield2()
        clock.advance(7, TimeUnit.DAYS)

        handleJob(posLinkToken, syncAll = false)
        assertDbShopifyMetafieldCountIs(1)

        handleJob(posLinkToken, syncAll = true)
        assertDbShopifyMetafieldCountIs(2)
    }

    @Test
    fun `uses paging for product retrieval`() {
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_INCLUDING_METAOBJECTS_REQUEST_LIMIT, 1)

        assertDbShopifyMetafieldCountIs(0)

        createProductWithMetafield()

        // Pull the first product
        handleJob(token = posLinkToken)
        assertDbShopifyMetafieldCountIs(1)

        clock.advance(1, TimeUnit.DAYS)
        createProductWithMetafield2()

        // Pull the first and second product
        handleJob(token = posLinkToken)
        handleJob(job = getMostRecentlyPublishedJobAndAssertCursor(expectedCursor = "2"))
        assertDbShopifyMetafieldCountIs(2)

        clock.advance(1, TimeUnit.DAYS)
        createProductWithMetafield3()

        // Pull the second and third product
        handleJob(token = posLinkToken)
        handleJob(job = getMostRecentlyPublishedJobAndAssertCursor(expectedCursor = "2"))
        assertDbShopifyMetafieldCountIs(3)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `can recover from product pull API failure when obtaining product information`() {
        productsGraphQLClient.failOnGetProductMetafieldsPage = 1

        createProductWithMetafield()
        val jobRun = handleJob(posLinkToken)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertDbShopifyMetafieldCountIs(0)
        assertThat(
            TestWarningAppender.removeLastMessageContaining(
                "Failed to load product metafield page from Shopify",
            ),
        ).isNotNull()

        productsGraphQLClient.failOnGetProductMetafieldsPage = null
        handleJob(posLinkToken)

        assertDbShopifyMetafieldCountIs(1)
    }

    @Test
    fun `skips the job when the Shopify access token is missing the metaobject access scopes`() {
        productsGraphQLClient.accessDeniedOnGetProductMetaobjects = true
        createProductWithMetafield()

        val jobRun = handleJob(posLinkToken)

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo(
                "Shopify access token is missing the access scopes required to read product metafields:" +
                    " read_content, read_metaobjects",
            )
        }
        assertDbShopifyMetafieldCountIs(0)

        productsGraphQLClient.accessDeniedOnGetProductMetaobjects = false
        handleJob(posLinkToken)

        assertDbShopifyMetafieldCountIs(1)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `dynamically request smaller page sizes when encountering timeout exceptions`() {
        val initialPageSize =
            (MINIMUM_SHOPIFY_API_PRODUCTS_PAGE_SIZE_THRESHOLD / SHOPIFY_API_PRODUCTS_PAGE_SIZE_DECAY_FACTOR).toInt()

        settingsMutator.writeSingleValue(
            setting = SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_INCLUDING_METAOBJECTS_REQUEST_LIMIT,
            value = initialPageSize,
        )

        graphQLKtorClient.throwInterruptedTimeoutException = true

        handleJob(posLinkToken)

        assertThat(
            TestWarningAppender.removeLastMessageContaining(
                "Failed to load page from Shopify while pulling product metafields and metaobjects with page size $initialPageSize",
            ),
        ).isNotNull()

        // We retry with page size 20 * 0.5 = 10
        assertThat(
            TestInfoAppender.removeLastMessageContaining(
                "Retrying page load from Shopify for product metafield and metaobject pull with page size $MINIMUM_SHOPIFY_API_PRODUCTS_PAGE_SIZE_THRESHOLD",
            ),
        ).isNotNull()

        // We retry at most once, with page size 10, since the minimum threshold is 10
        assertThat(
            TestInfoAppender.removeLastMessageContaining(
                "Retrying page load from Shopify for product metafield and metaobject pull with page size",
            ),
        ).isNull()
    }

    private fun setupSalesChannelBrand() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        posLinkToken = brandsPosTester.posLinkToken!!

        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken)
            posLinkId = dbPosLink.id
        }
    }

    private fun handleJob(
        token: Token<RETAILER_POS_LINK>,
        syncAll: Boolean = false,
    ): JobRun {
        return posLinkScoping.inTokenScopedContext(token, false) {
            shopifyProductMetafieldPullerJobHandler.handleInTokenScope(
                ShopifyProductMetafieldPullerJob(
                    identifierToken = token,
                    syncAll = syncAll,
                ),
            )
        }
    }

    private fun assertDbShopifyMetafieldAndDefinition(
        metafields: List<ShopifyMetafield>,
        expectedMetafieldVersion: Long = 0,
        expectedMetafieldDefinitionVersion: Long = 0,
    ) {
        for (metafield in metafields) {
            transactor.callPrimaryReadOnly { session ->
                val dbShopifyMetafield = ShopifyMetafieldQueries.getByExternalIds(
                    session = session,
                    posLinkId = posLinkId,
                    externalIds = setOf(metafield.id.toString()),
                ).first()
                with(dbShopifyMetafield) {
                    assertThat(externalId).isEqualTo(metafield.id.toString())
                    assertThat(ownerExternalId).isEqualTo(metafield.ownerId.toString())
                    assertThat(deleted).isFalse()
                    // after stored in MySQL JSON column, the order of the fields is lost. Parsing the json here ignores the field
                    // order and compare if the JSON values are equivalent
                    assertThat(isJsonValueEqualTo(metafield.value_!!, gson)).isTrue()
                    assertThat(version).isEqualTo(expectedMetafieldVersion)
                }

                // assert on metaobjects
                val expectedMetaobjects = metafield.reference?.let { listOf(it) } ?: metafield.references
                val expectedMetaobjectsByIds = expectedMetaobjects.associateBy { it.id!!.toString() }
                assertThat(dbShopifyMetafield.metaobjects).hasSize(expectedMetaobjects.size)
                for (dbMetaobject in dbShopifyMetafield.metaobjects) {
                    val expectedMetaobject = expectedMetaobjectsByIds.getValue(dbMetaobject.externalId)
                    assertThat(dbMetaobject.name).isEqualTo(expectedMetaobject.name)
                    assertThat(dbMetaobject.isFieldsEqualToJson(gson.toJson(expectedMetaobject.fields), gson)).isTrue()

                    val expectedMetaobjectDefinition = expectedMetaobject.definition!!
                    assertThat(dbMetaobject.shopifyMetaobjectDefinition.name).isEqualTo(expectedMetaobjectDefinition.name)
                    assertThat(dbMetaobject.shopifyMetaobjectDefinition.visibleInStorefront).isEqualTo(
                        DbShopifyMetaobjectDefinition.isVisibleInStorefront(
                            MetaobjectStorefrontAccess.valueOf(expectedMetaobjectDefinition.access!!.storefront!!.name),
                        ),
                    )
                }

                val dbShopifyMetafieldDefinition = dbShopifyMetafield.shopifyMetafieldDefinition
                val metafieldDefinition = metafield.definition!!
                with(dbShopifyMetafieldDefinition) {
                    assertThat(metafieldDefinitionGid).isEqualTo(
                        ShopifyGid.toGidString(ShopifyGid.Type.METAFIELD_DEFINITION, metafieldDefinition.id!!),
                    )
                    assertThat(namespace).isEqualTo(metafieldDefinition.namespace)
                    assertThat(key).isEqualTo(metafieldDefinition.key)
                    assertThat(name).isEqualTo(metafieldDefinition.name)
                    assertThat(ownerType).isEqualTo(
                        ShopifyMetafieldOwnerType.valueOf(metafieldDefinition.ownerType!!),
                    )
                    assertThat(type).isEqualTo(metafieldDefinition.type)
                    assertThat(visibleInStorefront).isEqualTo(
                        DbShopifyShopMetafieldDefinition.isVisibleInStorefront(
                            MetafieldStorefrontAccess.valueOf(metafieldDefinition.access!!.storefront!!.name),
                        ),
                    )
                    assertThat(version).isEqualTo(expectedMetafieldDefinitionVersion)
                }
            }
        }
    }

    private fun createProductWithMetafield(): ShopifyProduct {
        return shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "size",
                        namespace = "Shopify",
                        value_ = "Small",
                        description = "Size of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 1,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "size",
                            namespace = "Shopify",
                            name = "Size",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                ),
            ),
        )
    }

    private fun createProductWithMetafield2(): ShopifyProduct {
        return shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "material",
                        namespace = "Shopify",
                        value_ = "Cotton",
                        description = "Material of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 3,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "material",
                            namespace = "Shopify",
                            name = "Material",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                ),
            ),
        )
    }

    private fun createProductWithMetafield3(): ShopifyProduct {
        return shopifyClient.addProduct(
            ShopifyProduct(
                metafields = listOf(
                    ShopifyMetafield(
                        key = "color",
                        namespace = "Shopify",
                        value_ = "red",
                        description = "Color of the product",
                        ownerResource = "PRODUCT",
                        type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        definition = ShopifyMetafieldDefinition(
                            id = 2,
                            access = ShopifyMetafieldAccess(
                                storefront = PUBLIC_READ,
                            ),
                            key = "color",
                            namespace = "Shopify",
                            name = "Color",
                            ownerType = "PRODUCT",
                            type = SINGLE_LINE_TEXT_FIELD_METAFIELD_TYPE,
                        ),
                    ),
                ),
            ),
        )
    }

    private fun handleJob(
        job: ShopifyProductMetafieldPullerJob,
    ): JobRun {
        return posLinkScoping.inTokenScopedContext(job.identifierToken, false) {
            shopifyProductMetafieldPullerJobHandler.handleInTokenScope(job)
        }
    }

    private fun getMostRecentlyPublishedJobAndAssertCursor(expectedCursor: String): ShopifyProductMetafieldPullerJob {
        val job = jobPublisher.mostRecentPublishedJob<ShopifyProductMetafieldPullerJob>()
        assertThat(job.cursor).isEqualTo(expectedCursor)
        return job
    }

    private fun assertDbShopifyMetafieldCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnly { session ->
                session.createYawnCriteria(DbShopifyMetafieldTable).rowCount()
            },
        ).isEqualTo(count)
    }

    private fun assertDbShopifyMetafieldDefinitionCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnly { session ->
                session.createYawnCriteria(DbShopifyShopMetafieldDefinitionTable).rowCount()
            },
        ).isEqualTo(count)
    }

    private fun assertDbShopifyMetaobjectCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnly { session ->
                session.createYawnCriteria(DbShopifyMetaobjectTable).rowCount()
            },
        ).isEqualTo(count)
    }

    private fun assertDbShopifyMetaobjectDefinitionCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnly { session ->
                session.createYawnCriteria(DbShopifyMetaobjectDefinitionTable).rowCount()
            },
        ).isEqualTo(count)
    }
}
