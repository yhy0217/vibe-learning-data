package com.faire.shop_integration.syncpos.shopify

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.FakeImageDownloader
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.get
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2.Status.NOT_READY
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2.Status.READY
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import com.faire.shop_integration.syncpos.listener.PosSyncEventModule
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.GraphQLObjectMapper
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.clients.shopify.buildCommonGraphQLProduct
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLImage
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLMediaConnection
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLMoneyV2
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLProduct
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLProductOption
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLProductVariantConnection
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLProductVariantContextualPricing
import com.faire.test.shop_integration.clients.shopify.entities.CommonGraphQLSelectedOption
import com.faire.test.shop_integration.clients.shopify.generateGraphQLImage
import com.faire.test.shop_integration.clients.shopify.generateGraphQLMediaForImage
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.util.Modules
import com.graphql.client.shopify.generated.enums.CurrencyCode
import com.graphql.client.shopify.generated.enums.MediaStatus
import com.graphql.client.shopify.generated.enums.ProductStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.graphql.client.shopify.generated.getproducts.MediaImage as GetProductsGraphQLMediaImage
import com.graphql.client.shopify.generated.getproducts.Product as GetProductsGraphQLProduct

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyPosProductPersistorTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestBrandsShopifyModule(),
        object : PosSyncEventModule() {
            override fun configureListeners() {
                bindSynchronousEventListener().to<TestPosSyncEventListener>()
            }
        },
        object : KAbstractModule() {
            override fun configure() {
                multibind<ShopifyPosProductPersistedListener>().to<TestPosProductPersistedListener>()
            }
        },
    )

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor

    @Inject
    private lateinit var graphQLObjectMapper: GraphQLObjectMapper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var imageDownloader: FakeImageDownloader

    @Inject
    private lateinit var posProductPersistedListener: TestPosProductPersistedListener

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()

        shopifyClient.addLocation("Location 1")
        jobPublisher.publish(
            ShopifyLocationPullerJob(
                identifierToken = brandsPosTester.posLinkToken!!,
                syncAll = false,
            ),
        )
    }

    @Test
    fun `cannot save Shopify product if options do not match variations`() {
        val shopifyProduct = TestShopifyProductFactory.buildShopifyProduct(productIndex = 1)
            .copy(
                id = 1,
                updatedAt = clock.currentInstant().toString(),
                options = listOf(
                    ShopifyProductOption(
                        name = "Size",
                        values = listOf("Medium"),
                        position = 1,
                    ),
                    ShopifyProductOption(
                        name = "Color",
                        values = listOf("Blue"),
                        position = 2,
                    ),
                ),
                variants = listOf(
                    ShopifyProductVariant(
                        id = 1,
                        updatedAt = clock.currentInstant().toString(),
                        title = "Medium / Red",
                        price = "20.00",
                        option1 = "Medium",
                        option2 = "Red",
                    ),
                ),
            )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProduct(
                session = session,
                dbPosLink = dbPosLink,
                shopifyProduct = shopifyProduct,
            )
        }

        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Red is not a valid value for Shopify variant [id=1]." +
                    "Possible values for Color include: [Blue]",
            ),
        ).isNotNull()
    }

    @Test
    fun `cannot save Shopify product if options do not match variations using GraphQL`() {
        val now = clock.currentInstant()
        val product = buildCommonGraphQLProduct(productId = 1L, now = now)
        val productWithMismatchingOptionsAndVariations = product
            .copy(
                updatedAt = now,
                options = listOf(
                    CommonGraphQLProductOption(
                        id = ShopifyGid(ShopifyGid.Type.PRODUCT_OPTION, 1).toString(),
                        name = "Size",
                        values = listOf("Medium"),
                        position = 1,
                    ),
                    CommonGraphQLProductOption(
                        id = ShopifyGid(ShopifyGid.Type.PRODUCT_OPTION, 2).toString(),
                        name = "Color",
                        values = listOf("Blue"),
                        position = 2,
                    ),
                ),
                variants = CommonGraphQLProductVariantConnection(
                    nodes = listOf(
                        product.variants!!.nodes!!.single().copy(
                            updatedAt = now,
                            title = "Medium / Red",
                            price = "20.00",
                            selectedOptions = listOf(
                                CommonGraphQLSelectedOption(
                                    name = "Size",
                                    value = "Medium",
                                ),
                                CommonGraphQLSelectedOption(
                                    name = "Color",
                                    value = "Red",
                                ),
                            ),
                        ),
                    ),
                ),
            )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                product = graphQLObjectMapper.convertValue(productWithMismatchingOptionsAndVariations),
            )
        }

        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Red is not a valid value for Shopify variant [id=gid://shopify/ProductVariant/1]. " +
                    "Possible values for Color include: [Blue]",
            ),
        ).isNotNull()
    }

    @Test
    fun `DbPosImages are not duplicated when persisting using GraphQL`() {
        val now = clock.currentInstant()
        val baseProduct = buildCommonGraphQLProduct(productId = 1, numberOfVariants = 3, now = now)
        val imageNodes = listOf(generateGraphQLImage(productId = 1, imageId = 100L)) + baseProduct.images!!.nodes!!
        val extendedProduct = baseProduct.copy(
            id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT, 1000),
            updatedAt = now,
            media = CommonGraphQLMediaConnection(
                nodes = imageNodes.map { it.toCommonGraphQLMediaImage() },
            ),
            variants = CommonGraphQLProductVariantConnection(
                nodes = baseProduct.variants!!.nodes!!.mapIndexed { index, variant ->
                    variant.copy(
                        id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT_VARIANT, 100L + index),
                        updatedAt = now,
                    )
                },
            ),
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = createProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                product = graphQLObjectMapper.convertValue(extendedProduct),
            )

            // Our product should have 1 image of its own + 3 images from the variants. Make sure the structure in our DB
            // is correct.
            assertThat(dbPosProduct.imagesV2).hasSize(4)
            assertThat(dbPosProduct.imagesV2.map { it.externalId!!.toLong() }.sorted()).containsExactly(1, 2, 3, 100)
            assertThat(dbPosProduct.options).allSatisfy { option ->
                val optionIndex = option.sku!!.split(".").last()
                assertThat(option.imagesV2.single().externalId!!.toLong()).isEqualTo(optionIndex.toLong() + 1)
                assertThat(dbPosProduct.imagesV2).contains(option.imagesV2.single())
            }
        }

        // Update the product to replace the product image, as well as one variant.
        val newImageForVariant = generateGraphQLImage(productId = 1, imageId = 4)
        val updatedVariants = extendedProduct.variants!!.nodes!!.take(2) +
            baseProduct.variants!!.nodes!!.first().copy(
                id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT_VARIANT, 103),
                updatedAt = now,
                sku = "sku-1.3",
                selectedOptions = listOf(
                    CommonGraphQLSelectedOption(
                        name = "Option 1",
                        value = "Shopify Product Variant - 1.3",
                    ),
                ),
                image = CommonGraphQLImage(
                    id = newImageForVariant.id,
                    url = newImageForVariant.url,
                ),
                media = CommonGraphQLMediaConnection(
                    nodes = listOf(newImageForVariant.toCommonGraphQLMediaImage()),
                ),
            )
        val newImageNodes = listOf(
            generateGraphQLImage(productId = 1, imageId = 1),
            generateGraphQLImage(productId = 1, imageId = 2),
            newImageForVariant,
            generateGraphQLImage(productId = 1, imageId = 100),
        )
        val updatedProduct = extendedProduct.copy(
            updatedAt = now,
            media = CommonGraphQLMediaConnection(
                nodes = newImageNodes.map { it.toCommonGraphQLMediaImage() },
            ),
            variants = CommonGraphQLProductVariantConnection(
                nodes = updatedVariants,
            ),
            options = listOf(
                extendedProduct.options!!.first().copy(
                    values = updatedVariants.mapNotNull { it.selectedOptions!!.first().value },
                ),
            ),
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, "1000")
            updateProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                product = graphQLObjectMapper.convertValue(updatedProduct),
                shouldUndeleteProduct = false,
            )

            assertThat(dbPosProduct.imagesV2).hasSize(4)
            assertThat(dbPosProduct.imagesV2.map { it.externalId!!.toLong() }.sorted()).containsExactly(1, 2, 4, 100)

            val activeOptions = dbPosProduct.options.filterNot { it.deleted }
            assertThat(activeOptions).hasSize(3)
            assertThat(activeOptions).allSatisfy { option ->
                val optionIndex = option.sku!!.split(".").last()
                assertThat(option.imagesV2.single().externalId!!.toLong()).isEqualTo(optionIndex.toLong() + 1)
                assertThat(dbPosProduct.imagesV2).contains(option.imagesV2.single())
            }
        }
    }

    @Test
    fun `can save DbPosProduct with description of length more than 1024`() {
        val now = clock.currentInstant().toString()
        val baseProduct = TestShopifyProductFactory.buildShopifyProduct(productIndex = 1, numberOfVariants = 1)
        val longDescription = "a".repeat(4096)
        val externalId = 1000L

        val extendedProduct = baseProduct.copy(
            id = externalId,
            updatedAt = now,
            variants = baseProduct.variants.mapIndexed { index, variant ->
                variant.copy(id = 100L + index, updatedAt = now)
            },
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProduct(
                session = session,
                dbPosLink = dbPosLink,
                shopifyProduct = extendedProduct,
            )
        }

        val updatedProduct = extendedProduct.copy(
            updatedAt = now,
            bodyHtml = longDescription,
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, externalId.toString())
            updateProduct(
                session = session,
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                shopifyProduct = updatedProduct,
                shouldUndeleteProduct = false,
            )
            assertThat(dbPosProduct.description).isEqualTo(longDescription)
        }
    }

    @Test
    fun `can save DbPosProduct with description of length more than 1024 using GraphQL`() {
        val now = clock.currentInstant()
        val baseProduct = buildCommonGraphQLProduct(productId = 1, now = now)
        val longDescription = "a".repeat(4096)
        val externalId = 1000L

        val extendedProduct = baseProduct.copy(
            id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT, externalId),
            updatedAt = now,
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                product = graphQLObjectMapper.convertValue(extendedProduct),
            )
        }

        val updatedProduct = extendedProduct.copy(
            updatedAt = now,
            descriptionHtml = longDescription,
        )

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, externalId.toString())
            updateProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                product = graphQLObjectMapper.convertValue(updatedProduct),
                shouldUndeleteProduct = false,
            )
            assertThat(dbPosProduct.description).isEqualTo(longDescription)
        }
    }

    @Test
    fun `persist product category`() {
        val now = clock.currentInstant()
        val product = buildCommonGraphQLProduct(productId = 1, now = now)

        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                product = graphQLObjectMapper.convertValue(product),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, "1")
            assertThat(dbPosProduct.pos_product_category!!.name).isEqualTo("Product Type")
        }
    }

    @Test
    fun `recompute product option matches when updating products`() {
        val newSettings = brandsPosTester.getBrandSettings().copy(
            importProductsToFaireAs = PUBLISHED,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(
            id = 123,
            variantUpdatedAt = clock.currentInstant().toString(),
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProduct)
        }

        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = ALL_PRODUCTS,
            productCreationLifecycleState = DRAFT,
        )
        brandsPosTester.createBrandCatalogImport(brandCatalogImport)

        assertOptionMatchStatusForShopifyProduct(shopifyProduct.id!!, MatchStatus.MATCHED)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(shopifyProduct.id!!)
        }

        assertOptionMatchStatusForShopifyProduct(shopifyProduct.id!!, MatchStatus.UNMATCHED)

        // Relist the product and verify that option matches are recomputed
        clock.advance(1, TimeUnit.DAYS)
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.listProduct(shopifyProduct.id!!)
        }

        assertOptionMatchStatusForShopifyProduct(shopifyProduct.id!!, MatchStatus.MATCHED)
    }

    @Test
    fun `notify listeners once a product persisted from a REST payload is saved`() {
        val now = clock.currentInstant().toString()
        val baseProduct = TestShopifyProductFactory.buildShopifyProduct(productIndex = 1, numberOfVariants = 1)
        val shopifyProduct = baseProduct.copy(
            id = 1000L,
            updatedAt = now,
            variants = baseProduct.variants.mapIndexed { index, variant ->
                variant.copy(id = 100L + index, updatedAt = now)
            },
        )

        val posProductId = transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProduct(
                session = session,
                dbPosLink = dbPosLink,
                shopifyProduct = shopifyProduct,
            ).id
        }

        assertThat(posProductPersistedListener.persistedPosProducts)
            .containsExactly(brandsPosTester.posLinkToken!! to posProductId)
    }

    @Test
    fun `notify listeners once a product persisted from a GraphQL payload is saved`() {
        val product = buildCommonGraphQLProduct(productId = 1, now = clock.currentInstant())

        val posProductId = transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                product = graphQLObjectMapper.convertValue(product),
            ).id
        }

        assertThat(posProductPersistedListener.persistedPosProducts)
            .containsExactly(brandsPosTester.posLinkToken!! to posProductId)
    }

    private fun assertOptionMatchStatusForShopifyProduct(productExternalId: Long, expectedMatchStatus: MatchStatus) {
        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session,
                dbPosLink.token,
            )
            val dbPosProduct = PosProductQueries.singleByExternalId(session, dbPosLink.id, productExternalId.toString())
            val dbOption = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = dbBrandLink!!.id,
                posOptionIds = dbPosProduct.options.map { it.id },
            ).single()

            assertThat(dbOption.match_status).isEqualTo(expectedMatchStatus)
        }
    }

    private fun createProduct(
        session: WriteSession,
        dbPosLink: DbPosLink,
        shopifyProduct: ShopifyProduct,
    ): DbPosProduct {
        val dbPosProduct = shopifyDbPosProductPersistor.createProduct(
            session = session,
            dbPosLink = dbPosLink,
            shopifyProduct = shopifyProduct,
            useCompareAtPriceIfMeetsCriteria = true,
        )

        setImageBytes(shopifyProduct)

        return dbPosProduct
    }

    private fun updateProduct(
        session: WriteSession,
        dbPosLink: DbPosLink,
        dbPosProduct: DbPosProduct,
        shopifyProduct: ShopifyProduct,
        shouldUndeleteProduct: Boolean,
    ) {
        shopifyDbPosProductPersistor.updateProduct(
            session = session,
            dbPosLink = dbPosLink,
            dbPosProduct = dbPosProduct,
            shopifyProduct = shopifyProduct,
            useCompareAtPriceIfMeetsCriteria = true,
            shouldUndeleteProduct = shouldUndeleteProduct,
        )

        setImageBytes(shopifyProduct)
    }

    private fun createProductGraphQL(
        session: WriteSession,
        dbPosLink: DbPosLink,
        product: GetProductsGraphQLProduct,
    ): DbPosProduct {
        val dbPosProduct = shopifyDbPosProductPersistor.createProductGraphQL(
            session = session,
            dbPosLink = dbPosLink,
            product = product,
            useCompareAtPriceIfMeetsCriteria = true,
            useVariantPriceForShopCurrency = false,
            saveTemplateSuffix = false,
        )

        setImageBytes(product)

        return dbPosProduct
    }

    private fun updateProductGraphQL(
        session: WriteSession,
        dbPosLink: DbPosLink,
        dbPosProduct: DbPosProduct,
        product: GetProductsGraphQLProduct,
        shouldUndeleteProduct: Boolean,
    ) {
        shopifyDbPosProductPersistor.updateProductGraphQL(
            session = session,
            dbPosLink = dbPosLink,
            dbPosProduct = dbPosProduct,
            product = product,
            useCompareAtPriceIfMeetsCriteria = true,
            useVariantPriceForShopCurrency = false,
            shouldUndeleteProduct = shouldUndeleteProduct,
            saveTemplateSuffix = false,
        )

        setImageBytes(product)
    }

    private fun setImageBytes(shopifyProduct: ShopifyProduct) {
        for (imageUrl in shopifyProduct.images.mapNotNull { it.src }) {
            imageDownloader.setImageBytes(imageUrl)
        }
    }

    private fun setImageBytes(product: GetProductsGraphQLProduct) {
        val mediaImages = product.media.nodes.filterIsInstance<GetProductsGraphQLMediaImage>()
        for (imageUrl in mediaImages.mapNotNull { it.image?.url }) {
            imageDownloader.setImageBytes(imageUrl)
        }
    }

    @Nested
    inner class PropertyChangeTracking {
        @Inject
        private lateinit var posSyncEventListener: TestPosSyncEventListener

        @BeforeEach
        fun setup() {
            posSyncEventListener.reset()
        }

        @Test
        fun `when an untracked product property is updated, the change set does not include it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            updatePosProduct(
                posProductId,
                shopifyProduct.copy(
                    title = "Updated Title", // changes to title are not tracked
                ),
            )

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.isEmpty()).isTrue()
        }

        @Test
        fun `when an untracked GraphQL product property is updated, the change set does not include it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            updatePosProductGraphQL(
                posProductId,
                shopifyProduct.copy(
                    productType = "Another type", // changes to productType are not tracked
                ),
            )

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.isEmpty()).isTrue()
        }

        @Test
        fun `when product status is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            updatePosProduct(
                posProductId,
                shopifyProduct.copy(
                    updatedAt = clock.currentInstant().toString(),
                    status = ShopifyProduct.Status.active,
                ),
            )

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::status.name)

            val statusChange = changeSet[DbPosProduct::status]!!
            assertThat(statusChange.oldValue).isEqualTo(ShopifyProduct.Status.draft.name)
            assertThat(statusChange.newValue).isEqualTo(ShopifyProduct.Status.active.name)
        }

        @Test
        fun `when GraphQL product status is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            updatePosProductGraphQL(
                posProductId,
                shopifyProduct.copy(
                    updatedAt = clock.currentInstant(),
                    status = ProductStatus.ACTIVE,
                ),
            )

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::status.name)

            val statusChange = changeSet[DbPosProduct::status]!!
            assertThat(statusChange.oldValue).isEqualTo(ShopifyProduct.Status.draft.name)
            assertThat(statusChange.newValue).isEqualTo(ShopifyProduct.Status.active.name)
        }

        @Test
        fun `when product is relisted, the change set includes the deleted property`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            deletePosProduct(posProductId)

            // ensure the product is deleted before updating it
            transactor.callPrimary { session ->
                assertThat(session.get(posProductId)!!.deleted).isTrue()
            }

            updatePosProduct(
                posProductId,
                shopifyProduct.copy(
                    updatedAt = clock.currentInstant().toString(),
                    publishedAt = clock.currentInstant().toString(),
                    status = ShopifyProduct.Status.active,
                ),
            )

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsKey(DbPosProduct::deleted.name)

            val statusChange = changeSet[DbPosProduct::deleted]!!
            assertThat(statusChange.oldValue).isTrue()
            assertThat(statusChange.newValue).isFalse()
        }

        @Test
        fun `when GraphQL product is relisted, the change set includes the deleted property`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            deletePosProduct(posProductId)

            // ensure the product is deleted before updating it
            transactor.callPrimary { session ->
                assertThat(session.get(posProductId)!!.deleted).isTrue()
            }

            updatePosProductGraphQL(
                posProductId,
                shopifyProduct.copy(
                    updatedAt = clock.currentInstant(),
                    publishedAt = clock.currentInstant(),
                    status = ProductStatus.ACTIVE,
                ),
            )

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsKey(DbPosProduct::deleted.name)

            val statusChange = changeSet[DbPosProduct::deleted]!!
            assertThat(statusChange.oldValue).isTrue()
            assertThat(statusChange.newValue).isFalse()
        }

        @Test
        fun `when a product option name is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val updatedVariants = shopifyProduct.variants.mapIndexed { index, variant ->
                variant.copy(title = "Updated Option Name - $index")
            }
            val updatedProduct = shopifyProduct.copy(variants = updatedVariants)

            updatePosProduct(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertOnlyOptionNamesChanged(changeSet, updatedVariants.map { it.title })
        }

        @Test
        fun `when a GraphQL product option name is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val updatedVariants = shopifyProduct.variants!!.nodes!!.mapIndexed { index, variant ->
                variant.copy(title = "Updated Option Name - $index")
            }
            val updatedProduct = shopifyProduct.copy(
                variants = CommonGraphQLProductVariantConnection(
                    nodes = updatedVariants,
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertOnlyOptionNamesChanged(changeSet, updatedVariants.map { it.title })
        }

        private fun assertOnlyOptionNamesChanged(changeSet: ChangeSet, expectedNames: List<String?>) {
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            val optionChangeSets = optionCollectionChangeSet.updated.values
            assertThat(optionChangeSets).allSatisfy { optionChangeSet ->
                assertThat(optionChangeSet.changes).containsOnlyKeys(DbPosProductOption::name.name)
            }
            assertThat(optionChangeSets.map { it[DbPosProductOption::name]?.newValue })
                .containsExactlyInAnyOrderElementsOf(expectedNames)
        }

        @Test
        fun `when a product option is added, the change set includes it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val addedVariant = shopifyProduct.variants.first().copy(id = shopifyProduct.variants.first().id!! + 100L)
            val updatedVariants = shopifyProduct.variants + listOf(addedVariant)
            val updatedProduct = shopifyProduct.copy(variants = updatedVariants)

            updatePosProduct(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.added).containsExactly(getPosProductOptionId(addedVariant.id!!))
        }

        @Test
        fun `when a GraphQL product option is added, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val addedVariant = shopifyProduct.variants!!.nodes!!.first().copy(
                id = ShopifyGid.toGidString(
                    ShopifyGid.Type.PRODUCT_VARIANT,
                    101L,
                ),
            )
            val updatedVariants = shopifyProduct.variants!!.nodes!! + listOf(addedVariant)
            val updatedProduct = shopifyProduct.copy(
                variants = CommonGraphQLProductVariantConnection(
                    nodes = updatedVariants,
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.added)
                .containsExactly(
                    getPosProductOptionId(ShopifyGid.parseSafe(ShopifyGid.Type.PRODUCT_VARIANT, addedVariant.id!!).objectId),
                )
        }

        @Test
        fun `when a product option is removed, the change set includes it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val removedVariant = shopifyProduct.variants.last()
            val updatedProduct = shopifyProduct.copy(variants = shopifyProduct.variants.dropLast(1))

            updatePosProduct(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.removed).containsExactly(getPosProductOptionId(removedVariant.id!!))
        }

        @Test
        fun `when a GraphQL product option is removed, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val removedVariant = shopifyProduct.variants!!.nodes!!.last()
            val updatedProduct = shopifyProduct.copy(
                variants = CommonGraphQLProductVariantConnection(
                    nodes = shopifyProduct.variants!!.nodes!!.dropLast(1),
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.removed)
                .containsExactly(
                    getPosProductOptionId(
                        ShopifyGid.parseSafe(
                            ShopifyGid.Type.PRODUCT_VARIANT,
                            removedVariant.id!!,
                        ).objectId,
                    ),
                )
        }

        @Test
        fun `when a product option is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val variantToUpdate = shopifyProduct.variants.first()
            val variantPriceToUpdate = variantToUpdate.presentmentPrices.first()
            val removedVariantPrice = variantToUpdate.presentmentPrices.last()
            val updatedVariantPrice = variantPriceToUpdate.copy(
                price = variantPriceToUpdate.price!!.copy(
                    amount = "20",
                ),
            )
            val newVariantPrice = PresentmentPrice(
                price = PresentmentPrice.Price(
                    amount = "20",
                    currencyCode = CurrencyUnit.EUR.toString(),
                ),
            )
            val updatedVariant = variantToUpdate.copy(
                sku = "Updated SKU",
                presentmentPrices = listOf(updatedVariantPrice, newVariantPrice),
            )
            val updatedProduct = shopifyProduct.copy(variants = listOf(updatedVariant))

            updatePosProduct(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionId = getPosProductOptionId(updatedVariant.id!!)
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            // prices and sku changed in the option
            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(
                DbPosProductOption::prices.name,
                DbPosProductOption::sku.name,
            )

            // collection of prices had 1 added, 1 removed and 1 updated
            @Suppress("UNCHECKED_CAST")
            val priceCollectionChangeSet =
                updatedOptionChanges[DbPosProductOption::prices]!! as PropertyChange.Collection<String>
            assertThat(priceCollectionChangeSet.added).containsExactly(newVariantPrice.price!!.currencyCode)
            assertThat(priceCollectionChangeSet.removed).containsExactly(removedVariantPrice.price!!.currencyCode)
            assertThat(priceCollectionChangeSet.updated).containsOnlyKeys(updatedVariantPrice.price!!.currencyCode)

            // price_minor has changed from 10 to 20
            val updatedPriceChangeSet = priceCollectionChangeSet.updated.getValue(updatedVariantPrice.price!!.currencyCode!!)
            assertThat(updatedPriceChangeSet.changes).containsOnlyKeys(
                DbPosProductOptionPrice::price_minor.name,
                DbPosProductOptionPrice::regularPriceMinor.name,
            )
            assertThat(updatedPriceChangeSet[DbPosProductOptionPrice::price_minor]!!.oldValue).isEqualTo(1000L)
            assertThat(updatedPriceChangeSet[DbPosProductOptionPrice::price_minor]!!.newValue).isEqualTo(2000L)

            // sku has changed
            val skuChangeSet = updatedOptionChanges[DbPosProductOption::sku]!!
            assertThat(skuChangeSet.oldValue).isEqualTo(variantToUpdate.sku)
            assertThat(skuChangeSet.newValue).isEqualTo(updatedVariant.sku)
        }

        @Test
        fun `when a GraphQL product option is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL(removeContextualPrices = true)
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val shopifyProductWithSomePrices = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                variants = CommonGraphQLProductVariantConnection(
                    nodes = shopifyProduct.variants!!.nodes!!.map { variant ->
                        variant.copy(
                            contextualPricingDE = CommonGraphQLProductVariantContextualPricing(
                                price = CommonGraphQLMoneyV2(
                                    amount = "10",
                                    currencyCode = CurrencyCode.EUR,
                                ),
                            ),
                            contextualPricingGB = CommonGraphQLProductVariantContextualPricing(
                                price = CommonGraphQLMoneyV2(
                                    amount = "10",
                                    currencyCode = CurrencyCode.GBP,
                                ),
                            ),
                        )
                    },
                ),
            )
            updatePosProductGraphQL(posProductId, shopifyProductWithSomePrices)

            val variantToUpdate = shopifyProductWithSomePrices.variants!!.nodes!!.first().copy()
            val variantPriceToUpdate = variantToUpdate.contextualPricingDE!!
            val removedVariantPrice = variantToUpdate.contextualPricingGB!!
            val updatedVariantPrice = variantPriceToUpdate.copy(
                price = variantPriceToUpdate.price!!.copy(
                    amount = "20",
                ),
            )
            val newVariantPrice = CommonGraphQLProductVariantContextualPricing(
                price = CommonGraphQLMoneyV2(
                    amount = "20",
                    currencyCode = CurrencyCode.AUD,
                ),
            )
            val updatedVariant = variantToUpdate.copy(
                sku = "Updated SKU",
                contextualPricingGB = null,
                contextualPricingAU = newVariantPrice,
                contextualPricingDE = updatedVariantPrice,
            )
            val updatedProduct = shopifyProduct.copy(
                variants = CommonGraphQLProductVariantConnection(
                    nodes = listOf(updatedVariant),
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionId = getPosProductOptionId(
                ShopifyGid.parseSafe(ShopifyGid.Type.PRODUCT_VARIANT, updatedVariant.id!!).objectId,
            )
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            // sku and prices changed in the option
            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(
                DbPosProductOption::prices.name,
                DbPosProductOption::sku.name,
            )

            // collection of prices had 1 added, 1 removed and 1 updated
            @Suppress("UNCHECKED_CAST")
            val priceCollectionChangeSet =
                updatedOptionChanges[DbPosProductOption::prices]!! as PropertyChange.Collection<String>
            assertThat(priceCollectionChangeSet.added).containsExactly(newVariantPrice.price!!.currencyCode!!.name)
            assertThat(priceCollectionChangeSet.removed).containsExactly(removedVariantPrice.price!!.currencyCode!!.name)
            assertThat(priceCollectionChangeSet.updated).containsOnlyKeys(updatedVariantPrice.price!!.currencyCode!!.name)

            // price_minor has changed from 10 to 20
            val updatedPriceChangeSet = priceCollectionChangeSet.updated.getValue(
                updatedVariantPrice.price!!.currencyCode!!.name,
            )
            assertThat(updatedPriceChangeSet.changes).containsKeys(
                DbPosProductOptionPrice::price_minor.name,
                DbPosProductOptionPrice::regularPriceMinor.name,
            )
            assertThat(updatedPriceChangeSet[DbPosProductOptionPrice::price_minor]!!.oldValue).isEqualTo(1000L)
            assertThat(updatedPriceChangeSet[DbPosProductOptionPrice::price_minor]!!.newValue).isEqualTo(2000L)

            // sku has changed
            val skuChangeSet = updatedOptionChanges[DbPosProductOption::sku]!!
            assertThat(skuChangeSet.oldValue).isEqualTo(variantToUpdate.sku)
            assertThat(skuChangeSet.newValue).isEqualTo(updatedVariant.sku)
        }

        @Test
        fun `when a GraphQL product option image is updated to a different image on the product, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            // Assume the first image is currently used by the variant
            val currentImage = shopifyProduct.variants!!.nodes!![0].image!!
            val newImage = shopifyProduct.variants!!.nodes!![1].image!!

            // Set variant #1's image to the image on the second variant
            val updatedVariant = shopifyProduct.variants!!.nodes!!.first().copy(
                image = newImage,
                media = CommonGraphQLMediaConnection(
                    nodes = listOf(newImage.toCommonGraphQLMediaImage()),
                ),
            )
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                variants = CommonGraphQLProductVariantConnection(
                    nodes = listOf(updatedVariant),
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsKey(DbPosProduct::options.name)

            val optionId = getPosProductOptionId(
                ShopifyGid.parseSafe(ShopifyGid.Type.PRODUCT_VARIANT, updatedVariant.id!!).objectId,
            )
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(DbPosProductOption::imagesV2.name)

            val optionImageCollectionChangeSet = updatedOptionChanges[DbPosProductOption::imagesV2]
                as PropertyChange.Collection<Id<DbPosImageV2>>

            // Verify that the change set includes the removal of the old image and addition of the new image
            val (removedImageId, addedImageId) = transactor.callPrimaryReadOnly { session ->
                val dbPosImages = session.get(posProductId)!!.imagesV2
                val removedImage = dbPosImages.first { it.externalUrl == currentImage.url }
                val addedImage = dbPosImages.first { it.externalUrl == newImage.url }
                Pair(removedImage.id, addedImage.id)
            }

            assertThat(optionImageCollectionChangeSet.removed).containsExactly(removedImageId)
            assertThat(optionImageCollectionChangeSet.added).containsExactly(addedImageId)
        }

        @Test
        fun `when a GraphQL product option image is added, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val removedPosImageId = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.first().id
            }

            val newMedia = generateGraphQLMediaForImage(productId = 1, mediaImageId = 100)
            val variantWithNewImage = shopifyProduct.variants!!.nodes!!.first().copy(
                image = CommonGraphQLImage(
                    id = newMedia.image!!.id,
                    url = newMedia.image!!.url,
                ),
                media = CommonGraphQLMediaConnection(nodes = listOf(newMedia)),
            )
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                media = CommonGraphQLMediaConnection(
                    nodes = (shopifyProduct.media?.nodes ?: listOf()) + newMedia,
                ),
                variants = CommonGraphQLProductVariantConnection(
                    nodes = shopifyProduct.variants!!.nodes!!.map { variant ->
                        if (variant.id == variantWithNewImage.id) {
                            variantWithNewImage
                        } else {
                            variant
                        }
                    },
                ),
            )
            updatePosProductGraphQL(posProductId, updatedProduct)

            val addedPosImageId = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.single { it.externalUrl == newMedia.image!!.url }.id
            }

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name, DbPosProduct::imagesV2.name)

            val optionId = getPosProductOptionId(
                ShopifyGid.parseSafe(ShopifyGid.Type.PRODUCT_VARIANT, variantWithNewImage.id!!).objectId,
            )
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(DbPosProductOption::imagesV2.name)

            // Verify that the change set includes the removal of the old image and addition of the new image
            val optionImageCollectionChangeSet = updatedOptionChanges[DbPosProduct::imagesV2]
                as PropertyChange.Collection<Id<DbPosImageV2>>
            assertThat(optionImageCollectionChangeSet.removed).containsExactly(removedPosImageId)
            assertThat(optionImageCollectionChangeSet.added).containsExactly(addedPosImageId)
        }

        @Test
        fun `when a GraphQL product option image is removed, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val removedPosImageId = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.first().id
            }

            val variantWithNoImage = shopifyProduct.variants!!.nodes!!.first().copy(
                image = null,
                media = CommonGraphQLMediaConnection(nodes = listOf()),
            )
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                variants = CommonGraphQLProductVariantConnection(
                    nodes = listOf(variantWithNoImage),
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionId = getPosProductOptionId(
                ShopifyGid.parseSafe(ShopifyGid.Type.PRODUCT_VARIANT, variantWithNoImage.id!!).objectId,
            )
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(DbPosProductOption::imagesV2.name)

            val optionImageCollectionChangeSet = updatedOptionChanges[DbPosProduct::imagesV2]
                as PropertyChange.Collection<Id<DbPosImageV2>>
            assertThat(optionImageCollectionChangeSet.removed).hasSize(1)
            assertThat(optionImageCollectionChangeSet.removed).containsExactly(removedPosImageId)
        }

        @Test
        fun `when a GraphQL product image is added, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val newImage = generateGraphQLImage(productId = 1, imageId = 100)
            val imageNodes = shopifyProduct.images!!.nodes!! + newImage
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                media = CommonGraphQLMediaConnection(nodes = imageNodes.map { it.toCommonGraphQLMediaImage() }),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::imagesV2.name)

            val imageCollectionChangeSet = changeSet[DbPosProduct::imagesV2] as PropertyChange.Collection<Id<DbPosImageV2>>

            val newAddedImage = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.last()
            }
            assertThat(imageCollectionChangeSet.added).containsExactly(newAddedImage.id)
        }

        @Test
        fun `when a GraphQL product media image is added, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val newMedia = generateGraphQLMediaForImage(productId = 1, mediaImageId = 100)
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                media = CommonGraphQLMediaConnection(
                    nodes = (shopifyProduct.media?.nodes ?: listOf()) + newMedia,
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::imagesV2.name)

            val imageCollectionChangeSet = changeSet[DbPosProduct::imagesV2] as PropertyChange.Collection<Id<DbPosImageV2>>

            val newAddedImage = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.last()
            }
            assertThat(imageCollectionChangeSet.added).containsExactly(newAddedImage.id)
        }

        @Test
        fun `when a GraphQL product image is updated, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            assertThat(shopifyProduct.media?.nodes).hasSize(2)
            val imagesToUpdate = shopifyProduct.media?.nodes!!

            val updatedPosImageIds = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.map { it.id }
            }

            val updatedStatusImage = imagesToUpdate[0].copy(
                status = MediaStatus.UPLOADED,
            )

            val originalImageExternalUrl = imagesToUpdate[1].image!!.url
            val newImageExternalUrl = "https://example.com/new-image-url.png"
            val updatedUrlImage = imagesToUpdate[1].copy(
                image = imagesToUpdate[1].image?.copy(
                    url = newImageExternalUrl,
                ),
            )

            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                media = CommonGraphQLMediaConnection(
                    nodes = listOf(updatedStatusImage, updatedUrlImage),
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsKey(DbPosProduct::imagesV2.name)

            val imageCollectionChangeSet = changeSet[DbPosProduct::imagesV2] as PropertyChange.Collection<Id<DbPosImageV2>>

            assertThat(imageCollectionChangeSet.updated).containsOnlyKeys(updatedPosImageIds)
            assertThat(imageCollectionChangeSet.updated.getValue(updatedPosImageIds[0]).changes).isEqualTo(
                mapOf(
                    DbPosImageV2::status.name to PropertyChange.Scalar(
                        propertyName = DbPosImageV2::status.name,
                        oldValue = READY,
                        newValue = NOT_READY,
                    ),
                ),
            )
            assertThat(imageCollectionChangeSet.updated.getValue(updatedPosImageIds[1]).changes).isEqualTo(
                mapOf(
                    DbPosImageV2::externalUrl.name to PropertyChange.Scalar(
                        propertyName = DbPosImageV2::externalUrl.name,
                        oldValue = originalImageExternalUrl,
                        newValue = newImageExternalUrl,
                    ),
                ),
            )
        }

        @Test
        fun `when a GraphQL product image is removed, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            assertThat(shopifyProduct.media?.nodes).hasSize(2)
            val removedPosImageIds = transactor.callPrimaryReadOnly { session ->
                session.get(posProductId)!!.imagesV2.map { it.id }
            }

            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                media = CommonGraphQLMediaConnection(nodes = listOf()),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::imagesV2.name, DbPosProduct::options.name)

            val imageCollectionChangeSet = changeSet[DbPosProduct::imagesV2] as PropertyChange.Collection<Id<DbPosImageV2>>

            assertThat(imageCollectionChangeSet.removed).hasSize(2)
            assertThat(imageCollectionChangeSet.removed).containsExactlyElementsOf(removedPosImageIds)
        }

        @Test
        fun `when a GraphQL product's images are reordered, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            // Ensure there are multiple images on the product
            assertThat(shopifyProduct.media?.nodes).hasSizeGreaterThanOrEqualTo(2)

            // Reorder the images
            val reorderedImages = shopifyProduct.media!!.nodes!!.reversed()
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                media = CommonGraphQLMediaConnection(
                    nodes = reorderedImages,
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsKey(DbPosProduct::imagesV2.name)

            val imageCollectionChangeSet = changeSet[DbPosProduct::imagesV2] as PropertyChange.Collection<Id<DbPosImageV2>>

            // Verify that the change set includes the reordering
            assertThat(imageCollectionChangeSet.wasReordered).isTrue()
        }

        @Test
        fun `when a product option track_inventory is updated via REST, the change set includes it`() {
            val idAndShopifyProduct = createPosProduct()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val variantToUpdate = shopifyProduct.variants.first()
            val updatedVariant = variantToUpdate.copy(
                inventoryManagement = "shopify",
            )
            val updatedProduct = shopifyProduct.copy(
                variants = listOf(updatedVariant),
            )

            updatePosProduct(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionId = getPosProductOptionId(updatedVariant.id!!)
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(DbPosProductOption::track_inventory.name)

            val trackInventoryChange = updatedOptionChanges[DbPosProductOption::track_inventory]!!
            assertThat(trackInventoryChange.oldValue).isFalse()
            assertThat(trackInventoryChange.newValue).isTrue()
        }

        @Test
        fun `when a product option track_inventory is updated via GraphQL, the change set includes it`() {
            val idAndShopifyProduct = createPosProductGraphQL()
            val posProductId = idAndShopifyProduct.first
            val shopifyProduct = idAndShopifyProduct.second

            val variantToUpdate = shopifyProduct.variants!!.nodes!!.first()
            val updatedVariant = variantToUpdate.copy(
                inventoryItem = variantToUpdate.inventoryItem!!.copy(
                    tracked = false,
                ),
            )
            val updatedProduct = shopifyProduct.copy(
                updatedAt = clock.currentInstant(),
                variants = CommonGraphQLProductVariantConnection(
                    nodes = listOf(updatedVariant),
                ),
            )

            updatePosProductGraphQL(posProductId, updatedProduct)

            val changeSet = posSyncEventListener.assertWasCalledAndGetChangeSet()
            assertThat(changeSet.changes).containsOnlyKeys(DbPosProduct::options.name)

            val optionId = getPosProductOptionId(
                ShopifyGid.parseSafe(ShopifyGid.Type.PRODUCT_VARIANT, updatedVariant.id!!).objectId,
            )
            val optionCollectionChangeSet =
                changeSet[DbPosProduct::options] as PropertyChange.Collection<Id<DbPosProductOption>>
            assertThat(optionCollectionChangeSet.updated).containsOnlyKeys(optionId)

            val updatedOptionChanges = optionCollectionChangeSet.updated.getValue(optionId)
            assertThat(updatedOptionChanges.changes).containsOnlyKeys(DbPosProductOption::track_inventory.name)

            val trackInventoryChange = updatedOptionChanges[DbPosProductOption::track_inventory]!!
            assertThat(trackInventoryChange.oldValue).isTrue()
            assertThat(trackInventoryChange.newValue).isFalse()
        }

        private fun getPosProductOptionId(externalId: Long): Id<DbPosProductOption> {
            return transactor.callPrimaryReadOnly { session ->
                PosProductOptionQueries.singleByExternalId(
                    session,
                    brandsPosTester.posLinkId!!,
                    externalId.toString(),
                ).id
            }
        }

        private fun updatePosProduct(posProductId: Id<DbPosProduct>, updatedProduct: ShopifyProduct) {
            transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
                val dbPosProduct = session.get(posProductId)!!

                updateProduct(
                    session = session,
                    dbPosLink = dbPosLink,
                    dbPosProduct = dbPosProduct,
                    shopifyProduct = updatedProduct,
                    shouldUndeleteProduct = true,
                )
            }
        }

        private fun updatePosProductGraphQL(posProductId: Id<DbPosProduct>, updatedProduct: CommonGraphQLProduct) {
            transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
                val dbPosProduct = session.get(posProductId)!!

                updateProductGraphQL(
                    session = session,
                    dbPosLink = dbPosLink,
                    dbPosProduct = dbPosProduct,
                    product = graphQLObjectMapper.convertValue(updatedProduct),
                    shouldUndeleteProduct = true,
                )

                for (imageUrl in updatedProduct.media?.nodes?.mapNotNull { it.image }?.mapNotNull { it.url } ?: listOf()) {
                    imageDownloader.setImageBytes(imageUrl)
                }
            }
        }

        private fun deletePosProduct(posProductId: Id<DbPosProduct>) {
            transactor.callPrimary { session ->
                val dbPosProduct = session.get(posProductId)!!
                dbPosProduct.deleted = true
                session.update(dbPosProduct)
            }
        }

        private fun createPosProduct(): Pair<Id<DbPosProduct>, ShopifyProduct> {
            val templateProduct = TestShopifyProductFactory.buildShopifyProduct(
                productIndex = 1,
                numberOfVariants = 2,
                status = ShopifyProduct.Status.draft,
            )
            val product = templateProduct.copy(
                id = 1000L,
                updatedAt = clock.currentInstant().toString(),
                variants = templateProduct.variants.mapIndexed { index, variant ->
                    variant.copy(
                        id = 100L + index,
                        updatedAt = clock.currentInstant().toString(),
                        presentmentPrices = listOf(
                            PresentmentPrice(
                                price = PresentmentPrice.Price(
                                    amount = "10",
                                    currencyCode = CurrencyUnit.USD.toString(),
                                ),
                            ),
                            PresentmentPrice(
                                price = PresentmentPrice.Price(
                                    amount = "10",
                                    currencyCode = CurrencyUnit.CAD.toString(),
                                ),
                            ),
                        ),
                    )
                },
            )

            val posProductId = transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
                createProduct(
                    session = session,
                    dbPosLink = dbPosLink,
                    shopifyProduct = product,
                ).id
            }

            return posProductId to product
        }
    }

    private fun createPosProductGraphQL(removeContextualPrices: Boolean = false): Pair<Id<DbPosProduct>, CommonGraphQLProduct> {
        val now = clock.currentInstant()
        var product = buildCommonGraphQLProduct(
            productId = 1,
            numberOfVariants = 2,
            status = ProductStatus.DRAFT,
            now = now,
        )
        if (removeContextualPrices) {
            product = product.copy(
                variants = CommonGraphQLProductVariantConnection(
                    nodes = product.variants!!.nodes!!.map { variant ->
                        variant.copy(
                            contextualPricingCA = null,
                            contextualPricingUS = null,
                            contextualPricingDE = null,
                            contextualPricingGB = null,
                            contextualPricingAU = null,
                        )
                    },
                ),
            )
        }
        val posProductId = transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            createProductGraphQL(
                session = session,
                dbPosLink = dbPosLink,
                product = graphQLObjectMapper.convertValue(product),
            ).id
        }

        return posProductId to product
    }

    @Singleton
    internal class TestPosProductPersistedListener @Inject constructor() : ShopifyPosProductPersistedListener {
        val persistedPosProducts = mutableListOf<Pair<Token<RETAILER_POS_LINK>, Id<DbPosProduct>>>()

        override fun onPosProductPersisted(posLinkToken: Token<RETAILER_POS_LINK>, posProductId: Id<DbPosProduct>) {
            persistedPosProducts += posLinkToken to posProductId
        }
    }

    @Singleton
    internal class TestPosSyncEventListener @Inject constructor() : PosSyncEventListener {
        private var called = false

        private var calledWith: Triple<Token<RETAILER_POS_LINK>, Id<DbPosProduct>, ChangeSet?>? = null

        private val changeSet: ChangeSet?
            get() = calledWith?.third

        override fun onPosProductUpdated(
            posLinkToken: Token<RETAILER_POS_LINK>,
            posProductId: Id<DbPosProduct>,
            posProductChangeSet: ChangeSet,
        ) {
            called = true
            calledWith = Triple(posLinkToken, posProductId, posProductChangeSet)
        }

        fun reset() {
            called = false
            calledWith = null
        }

        fun assertWasCalledAndGetChangeSet(): ChangeSet {
            assertThat(called).isTrue()
            assertThat(changeSet).isNotNull()
            return changeSet!!
        }
    }
}
