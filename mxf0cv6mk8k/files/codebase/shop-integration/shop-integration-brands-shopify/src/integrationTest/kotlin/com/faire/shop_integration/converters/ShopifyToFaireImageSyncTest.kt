package com.faire.shop_integration.converters
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalImage
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.MatchedPosProductOptionToProductOptionToken
import com.faire.shop_integration.faire.brand.sync.content_sync.ShopifyToFaireImageMatcher
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyToFaireImageSyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyToFaireProductConverter: ShopifyToFaireProductConverter

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifyToFaireImageMatcherFactory: ShopifyToFaireImageMatcher.Factory

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyClient.addLocation("location 1")
        shopifyIntegrationTester.runPullTasks()
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync includes Faire image URL when product image match is found`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(102), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProduct)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        with(convertedProduct.images.single()) {
            assertThat(token).isEqualTo(faireProduct.images.single().token)
            assertThat(url).isEqualTo(faireProduct.images.single().url)
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
        with(convertedProduct.options.single().images.single()) {
            assertThat(token).isEqualTo(faireProduct.options.single().images.single().token)
            assertThat(url).isEqualTo(faireProduct.options.single().images.single().url)
            assertThat(type).isEqualTo(Image.Type.PRODUCT_OPTION)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync sets correct image types based on existing Faire image types`() {
        // Create a Shopify product with multiple images that will get pulled into the POS product
        val shopifyProduct = ShopifyProduct(
            id = 103,
            title = "Product with Multiple Images",
            status = ShopifyProduct.Status.active,
            images = listOf(
                ShopifyImage(
                    id = 201,
                    src = "https://example.com/product-image-null-type.jpg",
                ),
                ShopifyImage(
                    id = 202,
                    src = "https://example.com/product-image-hero-type.jpg",
                ),
                ShopifyImage(
                    id = 203,
                    src = "https://example.com/variant-image-null-type.jpg",
                    variantIds = listOf(302),
                ),
            ),
            variants = listOf(
                ShopifyProductVariant(
                    id = 302,
                    title = "Test Variant",
                    option1 = "Color1",
                    imageId = 203,
                ),
            ),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf("Color1"),
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct, enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val originalFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = originalFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create a Faire product with images having different types that match the POS product URLs:
        // - One image with no type (null) - should be set to PRODUCT
        // - One image with HERO type - should be overwritten to PRODUCT
        val faireProductWithMixedImageTypes = originalFaireProduct.copy(
            internalImages = listOf(
                InternalImage(
                    token = "i_no_type",
                    url = "https://example.com/product-image-null-type.jpg",
                    originalUrl = "https://example.com/product-image-null-type.jpg",
                    type = null, // No type set
                ),
                InternalImage(
                    token = "i_hero_type",
                    url = "https://example.com/product-image-hero-type.jpg",
                    originalUrl = "https://example.com/product-image-hero-type.jpg",
                    type = Image.Type.HERO, // HERO type set
                ),
            ),
            options = listOf(
                originalFaireProduct.options.single().copy(
                    internalImages = listOf(
                        InternalImage(
                            token = "i_option_no_type",
                            url = "https://example.com/variant-image-null-type.jpg",
                            originalUrl = "https://example.com/variant-image-null-type.jpg",
                            type = null, // No type set
                        ),
                    ),
                ),
            ),
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProductWithMixedImageTypes)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = originalFaireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProductWithMixedImageTypes,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        assertThat(convertedProduct.images).hasSize(3)

        // Image with no type should be set to PRODUCT
        with(convertedProduct.images.first { it.token == "i_no_type" }) {
            assertThat(token).isEqualTo("i_no_type")
            assertThat(url).isEqualTo("https://example.com/product-image-null-type.jpg")
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }

        // Image with HERO type should be overwritten to PRODUCT
        with(convertedProduct.images.first { it.token == "i_hero_type" }) {
            assertThat(token).isEqualTo("i_hero_type")
            assertThat(url).isEqualTo("https://example.com/product-image-hero-type.jpg")
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }

        // Verify option images have type PRODUCT_OPTION
        with(convertedProduct.options.single().images.single()) {
            assertThat(token).isEqualTo("i_option_no_type")
            assertThat(url).isEqualTo("https://example.com/variant-image-null-type.jpg")
            assertThat(type).isEqualTo(Image.Type.PRODUCT_OPTION)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync includes external URL when no product image match is found`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(102), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create matcher with an empty product so that no image matches can exist
        val emptyProduct = InternalProduct()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(emptyProduct)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = "p_test123".toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = emptyProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        with(convertedProduct.images.single()) {
            assertThat(token).isNull()
            assertThat(url).isEqualTo(shopifyProduct.images.single().src)
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
        with(convertedProduct.options.single().images.single()) {
            assertThat(token).isNull()
            assertThat(url).isEqualTo(shopifyProduct.images.single().src)
            assertThat(type).isEqualTo(Image.Type.PRODUCT_OPTION)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync dedupes images if multiple shopify images map to the same faire image`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 234, numberOfVariants = 1).copy(
            images = listOf(
                ShopifyImage(
                    id = 101,
                    src = "https://www.shopify.com/image1.jpg",
                ),
                ShopifyImage(
                    id = 102,
                    src = "https://www.shopify.com/image2.jpg",
                    variantIds = listOf(1001),
                ),
                ShopifyImage(
                    id = 103,
                    src = "https://www.shopify.com/image3.jpg",
                    variantIds = listOf(1002),
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct)

        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProduct)
        val convertedProduct = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            val dbImage1 = dbPosProduct.imagesV2.first()
            val dbDuplicateImage1 = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage1.sourceUrl,
                externalUrl = dbImage1.externalUrl,
                externalId = "1001",
                status = DbPosImageV2.Status.READY,
            )
            dbPosProduct.imagesV2.add(dbDuplicateImage1)
            session.update(dbPosProduct)

            return@callPrimary shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        assertThat(convertedProduct.images).hasSize(3)
        with(convertedProduct.images.first()) {
            assertThat(token).isEqualTo(faireProduct.images.first().token)
            assertThat(url).isEqualTo("https://www.shopify.com/image1.jpg")
            assertThat(sequence).isEqualTo(0)
        }
        with(convertedProduct.images[1]) {
            assertThat(token).isEqualTo(faireProduct.images[1].token)
            assertThat(url).isEqualTo("https://www.shopify.com/image2.jpg")
            assertThat(sequence).isEqualTo(1L)
        }
        with(convertedProduct.images[2]) {
            assertThat(token).isEqualTo(faireProduct.images[2].token)
            assertThat(url).isEqualTo("https://www.shopify.com/image3.jpg")
            assertThat(sequence).isEqualTo(2L)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync dedupes images with multiple images have duplicates`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 235, numberOfVariants = 1).copy(
            images = listOf(
                ShopifyImage(
                    id = 101,
                    src = "https://www.shopify.com/image1.jpg",
                ),
                ShopifyImage(
                    id = 102,
                    src = "https://www.shopify.com/image2.jpg",
                    variantIds = listOf(1001),
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct)

        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProduct)
        val convertedProduct = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            // Create pattern A B A B by adding duplicates of both images
            val dbImage1 = dbPosProduct.imagesV2[0] // A
            val dbImage2 = dbPosProduct.imagesV2[1] // B

            // Add duplicate of image1 (A)
            val dbDuplicateImage1 = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage1.sourceUrl,
                externalUrl = dbImage1.externalUrl,
                externalId = "1001",
                status = DbPosImageV2.Status.READY,
            )
            dbPosProduct.imagesV2.add(dbDuplicateImage1)

            // Add duplicate of image2 (B)
            val dbDuplicateImage2 = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage2.sourceUrl,
                externalUrl = dbImage2.externalUrl,
                externalId = "1002",
                status = DbPosImageV2.Status.READY,
            )
            dbPosProduct.imagesV2.add(dbDuplicateImage2)

            session.update(dbPosProduct)

            return@callPrimary shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Should have only 2 unique images despite having A B A B pattern (4 images total)
        assertThat(convertedProduct.images).hasSize(2)
        with(convertedProduct.images.first()) {
            assertThat(token).isEqualTo(faireProduct.images.first().token)
            assertThat(url).isEqualTo("https://www.shopify.com/image1.jpg")
            assertThat(sequence).isEqualTo(0)
        }
        with(convertedProduct.images[1]) {
            assertThat(token).isEqualTo(faireProduct.images.last().token)
            assertThat(url).isEqualTo("https://www.shopify.com/image2.jpg")
            assertThat(sequence).isEqualTo(1L)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync dedupes images with image with more than 2 instances of the same image`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 236, numberOfVariants = 1).copy(
            images = listOf(
                ShopifyImage(
                    id = 101,
                    src = "https://www.shopify.com/image1.jpg",
                ),
                ShopifyImage(
                    id = 102,
                    src = "https://www.shopify.com/image2.jpg",
                    variantIds = listOf(1001),
                ),
                ShopifyImage(
                    id = 103,
                    src = "https://www.shopify.com/image3.jpg",
                    variantIds = listOf(1002),
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct)

        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProduct)
        val convertedProduct = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            // Create pattern A B A A C by adding two more copies of image1 (A)
            val dbImage1 = dbPosProduct.imagesV2[0]
            val dbDuplicateImage1First = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage1.sourceUrl,
                externalUrl = dbImage1.externalUrl,
                externalId = "1001",
                status = DbPosImageV2.Status.READY,
            )
            val dbDuplicateImage1Second = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage1.sourceUrl,
                externalUrl = dbImage1.externalUrl,
                externalId = "1002",
                status = DbPosImageV2.Status.READY,
            )

            dbPosProduct.imagesV2 = mutableListOf(
                dbImage1, // A
                dbPosProduct.imagesV2[1], // B
                dbDuplicateImage1First, // A
                dbDuplicateImage1Second, // A
                dbPosProduct.imagesV2[2], // C
            )

            session.update(dbPosProduct)

            return@callPrimary shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Should have only 3 unique images
        assertThat(convertedProduct.images).hasSize(3)
        with(convertedProduct.images.first()) {
            assertThat(token).isEqualTo(faireProduct.images.first().token)
            assertThat(url).isEqualTo("https://www.shopify.com/image1.jpg")
            assertThat(sequence).isEqualTo(0)
        }
        with(convertedProduct.images[1]) {
            assertThat(token).isEqualTo(faireProduct.images[1].token)
            assertThat(url).isEqualTo("https://www.shopify.com/image2.jpg")
            assertThat(sequence).isEqualTo(1L)
        }
        with(convertedProduct.images[2]) {
            assertThat(token).isEqualTo(faireProduct.images[2].token)
            assertThat(url).isEqualTo("https://www.shopify.com/image3.jpg")
            assertThat(sequence).isEqualTo(2L)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync dedupes images with all the same image`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 237, numberOfVariants = 1).copy(
            images = listOf(
                ShopifyImage(
                    id = 101,
                    src = "https://www.shopify.com/image1.jpg",
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct)

        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProduct)
        val convertedProduct = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            // Create pattern A A A by adding two more copies of the same image
            val dbImage1 = dbPosProduct.imagesV2[0]

            val dbDuplicateImage1First = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage1.sourceUrl,
                externalUrl = dbImage1.externalUrl,
                externalId = "1001",
                status = DbPosImageV2.Status.READY,
            )
            dbPosProduct.imagesV2.add(dbDuplicateImage1First)

            val dbDuplicateImage1Second = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = dbImage1.sourceUrl,
                externalUrl = dbImage1.externalUrl,
                externalId = "1002",
                status = DbPosImageV2.Status.READY,
            )
            dbPosProduct.imagesV2.add(dbDuplicateImage1Second)

            session.update(dbPosProduct)

            return@callPrimary shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Should have only 1 unique image
        assertThat(convertedProduct.images).hasSize(1)
        with(convertedProduct.images.single()) {
            assertThat(token).isEqualTo(faireProduct.images.first().token)
            assertThat(url).isEqualTo("https://www.shopify.com/image1.jpg")
            assertThat(sequence).isEqualTo(0)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `toFaireBrandProductUpdateForImageSync logs image match results when images are matched`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(102), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        val faireProduct = faireProducts.single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Add images to the Faire product so that there are some matching Shopify images and some only on Faire
        val modifiedFaireProduct = faireProduct.copy(
            internalImages = faireProduct.internalImages + listOf(
                InternalImage(
                    token = "i_faire_only",
                    url = "https://faire.com/unique-faire-image.jpg",
                    originalUrl = "https://faire.com/unique-faire-image.jpg",
                ),
                InternalImage(
                    token = "i_faire_only_2",
                    url = "https://faire.com/unique-faire-image-2.jpg",
                    originalUrl = "https://faire.com/unique-faire-image-2.jpg",
                ),
            ),
            options = faireProduct.options.map { option ->
                option.copy(
                    internalImages = option.internalImages + listOf(
                        InternalImage(
                            token = "i_option_only",
                            url = "https://faire.com/option-only.jpg",
                            originalUrl = "https://faire.com/option-only.jpg",
                        ),
                    ),
                )
            },
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(modifiedFaireProduct)
        val posProductId = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            // Add image to the dbPosProduct to have images on Shopify that are not on the Faire product yet.
            val dbPosImage1 = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://shopify.com/image1.jpg",
                externalUrl = "https://shopify.com/image1.jpg",
                externalId = "1001",
                status = DbPosImageV2.Status.READY,
            )

            dbPosProduct.imagesV2.add(dbPosImage1)
            dbPosProduct.options.first().imagesV2.add(dbPosImage1)
            session.update(dbPosProduct)

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = modifiedFaireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )

            return@callPrimary dbPosProduct.id
        }

        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message.contains("Image match results for product") }
        assertThat(logEntry).isNotNull()
        with(logEntry!!) {
            assertThat(metadata["productToken"]).isEqualTo(faireProduct.token)
            assertThat(metadata["posProductId"]).isEqualTo(posProductId)
            assertThat(metadata["brandToken"]).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(metadata["matchedProductLevelImagesCount"]).isEqualTo(1) // 1 image on Shopify imported to Faire product
            assertThat(metadata["matchedProductOptionImagesCount"]).isEqualTo(1) // 1 image on Shopify imported to Faire option
            assertThat(metadata["totalPosProductLevelImages"]).isEqualTo(2) // 1 image already on Faire, 1 added directly
            assertThat(metadata["totalPosOptionLevelImages"]).isEqualTo(2) // 1 image already on Faire option, 1 added directly
            assertThat(metadata["totalFaireProductLevelImagesBeforeSync"]).isEqualTo(3) // 2 added to Faire, 1 matched to Shopify
            assertThat(metadata["totalFaireOptionLevelImagesBeforeSync"]).isEqualTo(2) // 1 added to Faire, 1 matched to Shopify
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync excludes images from soft deleted Faire options`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(102), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create a modified Faire product with multiple options, including one that is soft deleted
        val softDeletedUnmatchedProductOptionImage = InternalImage(
            token = "i_soft_deleted_option_image",
            url = "https://faire.com/soft-deleted-option-image.jpg",
            originalUrl = "https://faire.com/soft-deleted-option-image.jpg",
        )
        val unmatchedProductOptionImage = InternalImage(
            token = "i_active_unmatched_option_image",
            url = "https://faire.com/active-unmatched-option-image.jpg",
            originalUrl = "https://faire.com/active-unmatched-option-image.jpg",
        )
        val modifiedFaireProduct = faireProduct.copy(
            options = faireProduct.options + listOf(
                faireProduct.options.single().copy(
                    token = "po_soft_deleted_option",
                    lifecycleState = LifecycleState.SOFT_DELETED,
                    internalImages = listOf(softDeletedUnmatchedProductOptionImage),
                ),
                faireProduct.options.single().copy(
                    token = "po_active_unmatched_option",
                    lifecycleState = LifecycleState.PUBLISHED,
                    internalImages = listOf(unmatchedProductOptionImage),
                ),
            ),
            internalImages = faireProduct.internalImages + listOf(
                softDeletedUnmatchedProductOptionImage,
                unmatchedProductOptionImage,
            ),
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(modifiedFaireProduct)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = modifiedFaireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Verify that the image from the soft deleted, unmatched option is NOT included in the product images
        val productImageTokens = convertedProduct.images.mapNotNull { it.token }
        assertThat(productImageTokens).doesNotContain("i_soft_deleted_option_image")

        // Verify that the image from the published unmatched option IS included in the product images
        assertThat(productImageTokens).contains("i_active_unmatched_option_image")
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync sets image type for product option images`() {
        // Create a Shopify product with variant images
        val shopifyProduct = ShopifyProduct(
            id = 104,
            title = "Product with Variant Images",
            status = ShopifyProduct.Status.active,
            images = listOf(
                ShopifyImage(
                    id = 204,
                    src = "https://example.com/product-image.jpg",
                ),
                ShopifyImage(
                    id = 205,
                    src = "https://example.com/variant-image-1.jpg",
                    variantIds = listOf(303),
                ),
            ),
            variants = listOf(
                ShopifyProductVariant(
                    id = 303,
                    title = "Test Variant",
                    option1 = "Color1",
                    imageId = 205,
                ),
            ),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf("Color1"),
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct, enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val originalFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = originalFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create a Faire product with option image that has PRODUCT type already set
        val faireProductWithOptionImages = originalFaireProduct.copy(
            internalImages = listOf(
                InternalImage(
                    token = "i_product_image",
                    url = "https://example.com/product-image.jpg",
                    originalUrl = "https://example.com/product-image.jpg",
                    type = null,
                ),
            ),
            options = listOf(
                originalFaireProduct.options.single().copy(
                    internalImages = listOf(
                        InternalImage(
                            token = "i_option_with_product_type",
                            url = "https://example.com/variant-image-1.jpg",
                            originalUrl = "https://example.com/variant-image-1.jpg",
                            type = Image.Type.PRODUCT,
                        ),
                    ),
                ),
            ),
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProductWithOptionImages)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = originalFaireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProductWithOptionImages,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Verify that product-level images have their type set
        for (convertedImage in convertedProduct.images) {
            assertThat(convertedImage.type).isEqualTo(Image.Type.PRODUCT)
        }

        // Verify that option images are always set to PRODUCT_OPTION
        val optionImages = convertedProduct.options.single().images
        assertThat(optionImages).hasSize(1)
        assertThat(optionImages.single().type).isEqualTo(Image.Type.PRODUCT_OPTION)
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync sets image type for faire only option images`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(105), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create Faire-only option images (options that exist on Faire but not matched to Shopify)
        val faireOnlyOptionImageWithNoType = InternalImage(
            token = "i_faire_only_no_type",
            url = "https://faire.com/faire-only-image-no-type.jpg",
            originalUrl = "https://faire.com/faire-only-image-no-type.jpg",
            type = null,
        )
        val faireOnlyOptionImageWithHeroType = InternalImage(
            token = "i_faire_only_hero_type",
            url = "https://faire.com/faire-only-image-hero-type.jpg",
            originalUrl = "https://faire.com/faire-only-image-hero-type.jpg",
            type = Image.Type.HERO,
        )

        val modifiedFaireProduct = faireProduct.copy(
            options = faireProduct.options + listOf(
                faireProduct.options.single().copy(
                    token = "po_faire_only_option_1",
                    lifecycleState = LifecycleState.PUBLISHED,
                    internalImages = listOf(faireOnlyOptionImageWithNoType),
                ),
                faireProduct.options.single().copy(
                    token = "po_faire_only_option_2",
                    lifecycleState = LifecycleState.PUBLISHED,
                    internalImages = listOf(faireOnlyOptionImageWithHeroType),
                ),
            ),
            internalImages = faireProduct.internalImages + listOf(
                faireOnlyOptionImageWithNoType,
                faireOnlyOptionImageWithHeroType,
            ),
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(modifiedFaireProduct)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = modifiedFaireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Verify that Faire-only option images are included in product-level images
        val productImageTokens = convertedProduct.images.mapNotNull { it.token }
        assertThat(productImageTokens).contains("i_faire_only_no_type", "i_faire_only_hero_type")

        // Verify that the image with no type gets PRODUCT type set
        with(convertedProduct.images.first { it.token == "i_faire_only_no_type" }) {
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }

        // Verify that the image with HERO type gets overwritten to PRODUCT
        with(convertedProduct.images.first { it.token == "i_faire_only_hero_type" }) {
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync preserves tags for matched product and option images`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(106), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val originalFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = originalFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create a Faire product with tagged images
        val productImageTags = listOf("lifestyle", "hero")
        val optionImageTags = listOf("variant", "primary")
        val faireProductWithTaggedImages = originalFaireProduct.copy(
            internalImages = listOf(
                InternalImage(
                    token = "i_product_with_tags",
                    url = shopifyProduct.images.single().src,
                    originalUrl = shopifyProduct.images.single().src,
                    type = Image.Type.PRODUCT,
                    tags = productImageTags,
                ),
            ),
            options = listOf(
                originalFaireProduct.options.single().copy(
                    internalImages = listOf(
                        InternalImage(
                            token = "i_option_with_tags",
                            url = shopifyProduct.images.single().src,
                            originalUrl = shopifyProduct.images.single().src,
                            type = Image.Type.PRODUCT_OPTION,
                            tags = optionImageTags,
                        ),
                    ),
                ),
            ),
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(faireProductWithTaggedImages)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = originalFaireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = faireProductWithTaggedImages,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Verify that product image tags are preserved
        with(convertedProduct.images.single()) {
            assertThat(token).isEqualTo("i_product_with_tags")
            assertThat(tags).containsExactlyInAnyOrderElementsOf(productImageTags)
        }

        // Verify that option image tags are preserved
        with(convertedProduct.options.single().images.single()) {
            assertThat(token).isEqualTo("i_option_with_tags")
            assertThat(tags).containsExactlyInAnyOrderElementsOf(optionImageTags)
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync has empty tags for unmatched images`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(107), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create an empty matcher so no images will match
        val emptyProduct = InternalProduct()
        val imageMatcher = shopifyToFaireImageMatcherFactory.create(emptyProduct)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = "p_test456".toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = emptyProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Verify that product image has empty tags (no match found)
        with(convertedProduct.images.single()) {
            assertThat(token).isNull()
            assertThat(tags).isEmpty()
        }

        // Verify that option image has empty tags (no match found)
        with(convertedProduct.options.single().images.single()) {
            assertThat(token).isNull()
            assertThat(tags).isEmpty()
        }
    }

    @Test
    fun `toFaireBrandProductUpdateForImageSync preserves tags for Faire-only option images`() {
        val shopifyProduct = shopifyClient.addProduct(buildValidShopifyProductWithVariantImages(108), enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Create Faire-only option images (options not matched to Shopify) with tags
        val faireOnlyOptionImageTags = listOf("exclusive", "faire-only")
        val faireOnlyOptionImage = InternalImage(
            token = "i_faire_only_with_tags",
            url = "https://faire.com/faire-only-image.jpg",
            originalUrl = "https://faire.com/faire-only-image.jpg",
            type = Image.Type.PRODUCT,
            tags = faireOnlyOptionImageTags,
        )

        val modifiedFaireProduct = faireProduct.copy(
            options = faireProduct.options + listOf(
                faireProduct.options.single().copy(
                    token = "po_faire_only_option",
                    lifecycleState = LifecycleState.PUBLISHED,
                    internalImages = listOf(faireOnlyOptionImage),
                ),
            ),
            internalImages = faireProduct.internalImages + listOf(faireOnlyOptionImage),
        )

        val imageMatcher = shopifyToFaireImageMatcherFactory.create(modifiedFaireProduct)
        val convertedProduct = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            )

            shopifyToFaireProductConverter.toFaireBrandProductUpdateForImageSync(
                session = session,
                dbPosProduct = dbPosProduct,
                faireProductToken = faireProduct.token!!.toToken(),
                faireBrandToken = brandsPosTester.brandToken,
                shopifyToFaireImageMatcher = imageMatcher,
                existingFaireProduct = modifiedFaireProduct,
                matchedPosProductOptionsData = listOf(
                    MatchedPosProductOptionToProductOptionToken(
                        dbPosProductOption = dbPosProduct.options.single(),
                        faireProductOptionToken = faireProductOptionToken,
                    ),
                ),
            )
        }

        // Verify that the Faire-only option image is included in product-level images
        val faireOnlyImage = convertedProduct.images.firstOrNull { it.token == "i_faire_only_with_tags" }
        assertThat(faireOnlyImage).isNotNull()

        // Verify that the tags are preserved
        with(faireOnlyImage!!) {
            assertThat(tags).containsExactlyInAnyOrderElementsOf(faireOnlyOptionImageTags)
        }
    }
}

private fun buildValidShopifyProductWithVariantImages(productId: Long): ShopifyProduct {
    return ShopifyProduct(
        id = productId,
        title = "Product with Variant Images",
        status = ShopifyProduct.Status.active,
        images = listOf(
            ShopifyImage(
                id = 202,
                src = "https://example.com/variant-image1.jpg",
                variantIds = listOf(302),
            ),
        ),
        variants = listOf(
            ShopifyProductVariant(
                id = 302,
                title = "Variant with Image",
                option1 = "Option1",
                imageId = 202,
            ),
        ),
    )
}
