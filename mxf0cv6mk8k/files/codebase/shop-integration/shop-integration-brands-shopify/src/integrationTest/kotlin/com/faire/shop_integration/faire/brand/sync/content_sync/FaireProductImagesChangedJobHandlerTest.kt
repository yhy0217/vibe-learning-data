package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.TestProductImageCreator
import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.MutableCollectionChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.flatMapNotNull
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Image
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2.Status
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.RunJobs
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@Suppress("LargeClass")
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FaireProductImagesChangedJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productImageCreator: TestProductImageCreator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireProductImagesChangedJobHandler: FaireProductImagesChangedJobHandler

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        brandsPosTester.enableContentSyncFields(pushImages = true)
        setupSingleProduct()
    }

    @Test
    fun `retry job on transient errors`() {
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/$productToken",
                    message = "Something goes wrong",
                    reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                ),
            ),
        )

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(),
        )

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(jobRun.message)
            .isEqualTo("Failed to sync product [$productToken] images with Faire.")
    }

    @Test
    fun `abort job due to non-transient API exception`() {
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/$productToken",
                    message = "Failed to sync product content to Faire",
                    reason = ApiFailureReason.BUSINESS_LOGIC_OTHER,
                ),
            ),
        )

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(),
        )
        assertThat(
            TestErrorAppender.removeLastMessageContaining(
                "Failed to sync product images to Faire",
            ),
        )
            .isNotEmpty()

        assertThat(jobRun.state).isEqualTo(RunState.ABORTED)
        assertThat(jobRun.message)
            .isEqualTo("Failed to sync product [$productToken] images with Faire due to non-transient error.")
    }

    @Test
    @RunJobs
    fun `job skips when image sync is disabled before the scoped backfill runs`() {
        val posImageId = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            val dbPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/media-image-1.jpg",
                externalUrl = "https://www.shopify.com/media-image-1.jpg",
                externalId = "123",
                status = Status.READY,
            )

            dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
            session.update(dbPosProduct)
            dbPosImage.id
        }

        brandsPosTester.enableContentSyncFields(pushImages = false)

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        imagesChangeSet.trackAddedItem(posImageId)

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(
                changeSet = imagesChangeSet.toChangeSet(DbPosProduct::imagesV2),
            ).copy(
                pushAllImages = true,
                fields = setOf(ContentSyncField.IMAGES),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Brand does not have product image sync enabled.")
    }

    @Test
    @RunJobs
    fun `job pushes images to Faire for new images added`() {
        val posImageId = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            val dbPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/media-image-1.jpg",
                externalUrl = "https://www.shopify.com/media-image-1.jpg",
                externalId = "123",
                status = Status.READY,
            )

            dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
            session.update(dbPosProduct)
            dbPosImage.id
        }

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        imagesChangeSet.trackAddedItem(posImageId)

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val faireProduct = faireProducts.single()
        assertThat(faireProduct.images).hasSize(1)
        assertThat(faireProduct.images.single().url).isEqualTo("https://www.shopify.com/media-image-1.jpg")
    }

    @Test
    @RunJobs
    fun `images will not be re-uploaded if we find the same image exists by original URL`() {
        val initialFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val initialFaireImage = initialFaireProduct.images.single()

        // Add another image to the product
        val posImageId = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            val dbPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/new-media-image-1.jpg",
                externalUrl = "https://www.shopify.com/new-media-image-1.jpg",
                externalId = "123",
                status = Status.READY,
            )

            dbPosProduct.imagesV2 += listOf(dbPosImage)
            session.update(dbPosProduct)

            dbPosImage.id
        }

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        imagesChangeSet.trackAddedItem(posImageId)

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProductWithNewImage = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProductWithNewImage.images).hasSize(2)

        // Confirm that the first image is unchanged and the new image is added
        val firstImage = faireProductWithNewImage.images.first()
        with(firstImage) {
            assertThat(token!!.toToken<IMAGE>()).isEqualTo(initialFaireImage.token!!.toToken<IMAGE>())
            assertThat(url).isEqualTo(initialFaireImage.url)
        }
        val newImage = faireProductWithNewImage.images.last()
        with(newImage) {
            assertThat(token!!.toToken<IMAGE>()).isNotEqualTo(initialFaireImage.token!!.toToken<IMAGE>())
            assertThat(url).isEqualTo("https://www.shopify.com/new-media-image-1.jpg")
        }
    }

    @Test
    @RunJobs
    fun `images will not be re-uploaded if we find the same image exists by image hash`() {
        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        val initialFaireImage = initialFaireProducts.single().images.single()

        // Create a new pos image with the same hash that will belong to a Faire image
        val imageHash = "abc123hash"
        val posImageExternalUrl = "https://www.shopify.com/new-media-image-1.jpg"
        val posImageId = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            val dbNewPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = posImageExternalUrl,
                externalUrl = posImageExternalUrl,
                externalId = "123",
                status = Status.READY,
            )
            // Set the image hash for the new image
            dbNewPosImage.imageHash = imageHash
            session.update(dbNewPosImage)

            dbPosProduct.imagesV2 += listOf(dbNewPosImage)
            session.update(dbPosProduct)

            dbNewPosImage.id
        }

        // Create a new image directly on Faire which will match to the new pos image by hash
        val cdnImageUrl = "https://images-faire.test/$imageHash.jpg"
        replaceProductImages(
            listOf(
                initialFaireImage,
                Image(
                    url = cdnImageUrl,
                ),
            ),
        )

        val updatedProductWithImage = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        val expectedImageToken = updatedProductWithImage.single().images.single { it.url == cdnImageUrl }.token

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        imagesChangeSet.trackAddedItem(posImageId)

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProductWithNewImage = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProductWithNewImage.images).hasSize(2)

        // First image is unchanged
        val firstImage = faireProductWithNewImage.internalImages.first()
        with(firstImage) {
            assertThat(token!!.toToken<IMAGE>()).isEqualTo(initialFaireImage.token!!.toToken<IMAGE>())
            assertThat(url).isEqualTo(initialFaireImage.url)
            assertThat(originalUrl).isEqualTo(initialFaireImage.url)
        }

        // Image added to the pos product is matched to the new Faire image
        val newImage = faireProductWithNewImage.internalImages.last()
        with(newImage) {
            assertThat(token!!.toToken<IMAGE>()).isEqualTo(expectedImageToken!!.toToken<IMAGE>())
            // Confirm that the originalUrl is not equal to the pos image external url, meaning that the images
            // must have been matched by hash
            assertThat(originalUrl).isNotEqualTo(posImageExternalUrl)
            assertThat(url).isEqualTo(cdnImageUrl)
        }
    }

    @Test
    fun `option-level images are not re-uploaded when they match to existing images`() {
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val multiVariantFaireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }

        val variantToReplaceImage = multiVariantShopifyProduct.variants.last()
        val expectedOptionImageTokens = multiVariantFaireProduct.options
            .filter { it.name != variantToReplaceImage.option1 }
            .flatMapNotNull { option ->
                option.images.map { it.token }
            }

        // Modify option-level images to trigger option image syncing
        val newImage = ShopifyImage(
            id = 333,
            src = "https://www.shopify.com/new-option-image.jpg",
            variantIds = listOf(multiVariantShopifyProduct.variants[2].id!!),
        )
        val updatedVariant = variantToReplaceImage.copy(
            imageId = newImage.id,
        )
        shopifyClient.updateProduct(
            multiVariantShopifyProduct.copy(
                images = multiVariantShopifyProduct.images + listOf(newImage),
                variants = multiVariantShopifyProduct.variants.take(2) + listOf(updatedVariant),
            ),
        )

        // Pull the image changes
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        // Assert that the option images are not re-uploaded
        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == multiVariantFaireProduct.token }

        val allOptionImageTokens = updatedFaireProduct.options.flatMap { it.images.map { it.token } }
        assertThat(allOptionImageTokens).containsAll(expectedOptionImageTokens)
    }

    @Test
    fun `job pushes images to Faire for images removed`() {
        val removedPosImageId = transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            val removedPosImageId = dbPosProduct.imagesV2.single().id

            val dbPosImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/media-image-1.jpg",
                externalUrl = "https://www.shopify.com/media-image-1.jpg",
                externalId = "123",
                status = Status.READY,
            )

            dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
            session.update(dbPosProduct)
            removedPosImageId
        }

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        imagesChangeSet.trackRemovedItem(removedPosImageId)

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val faireProduct = faireProducts.single()
        assertThat(faireProduct.images).hasSize(1)
        with(faireProduct.images.single()) {
            assertThat(url).isEqualTo("https://www.shopify.com/media-image-1.jpg")
        }
    }

    @Test
    fun `job pushes images to Faire for images reordered`() {
        // Add 3 images to product
        val addImagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            val dbPosImages = (0..2).map { i ->
                val dbPosImage = DbPosImageV2.Factory.create(
                    session = session,
                    sourceUrl = "https://www.shopify.com/media-image-$i.jpg",
                    externalUrl = "https://www.shopify.com/media-image-$i.jpg",
                    externalId = i.toString(),
                    status = Status.READY,
                )
                addImagesChangeSet.trackAddedItem(dbPosImage.id)
                dbPosImage
            }

            dbPosProduct.imagesV2 = dbPosImages.toMutableList()
            session.update(dbPosProduct)
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(addImagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val faireProduct = faireProducts.single()
        assertThat(faireProduct.images).hasSize(3)
        assertThat(faireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/media-image-0.jpg",
            "https://www.shopify.com/media-image-1.jpg",
            "https://www.shopify.com/media-image-2.jpg",
        )
        assertThat(faireProduct.images).extracting<Long> { it.sequence }.containsExactly(0, 1, 2)

        // Reorder the images
        val imagesReorderedChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)

            dbPosProduct.imagesV2 = dbPosProduct.imagesV2.reversed().toMutableList()
            session.update(dbPosProduct)

            for (i in 0..(dbPosProduct.imagesV2.size - 1)) {
                val dbPosImage = dbPosProduct.imagesV2[i]
                val imageChangeSet = MutableChangeSet()
                val oldSequenceValue = dbPosProduct.imagesV2.size - i - 1

                imageChangeSet += PropertyChange.Scalar(
                    "sequence",
                    oldValue = oldSequenceValue.toString(),
                    newValue = i.toString(),
                )

                imagesReorderedChangeSet.trackUpdatedItem(dbPosImage.id, imageChangeSet)
            }
        }

        val reorderImagesJobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesReorderedChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(reorderImagesJobRun.state).isEqualTo(RunState.DONE)
        assertThat(reorderImagesJobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProductsAfterReordering = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterReordering).hasSize(1)
        val faireProductAfterReordering = faireProductsAfterReordering.single()
        assertThat(faireProductAfterReordering.images).hasSize(3)
        assertThat(faireProductAfterReordering.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/media-image-2.jpg",
            "https://www.shopify.com/media-image-1.jpg",
            "https://www.shopify.com/media-image-0.jpg",
        )
        assertThat(faireProductAfterReordering.images).extracting<Long> { it.sequence }.containsExactly(0, 1, 2)
    }

    @Test
    fun `job preserves existing Faire image when all POS images are removed`() {
        val initialFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        val initialImage = initialFaireProduct.images.single()

        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.imagesV2 = mutableListOf()
            session.update(dbPosProduct)
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                pushAllImages = true,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val faireProduct = faireProducts.single()
        // Under event replication, the initial Faire product image is preserved
        // since products must always have at least one image
        assertThat(faireProduct.images).hasSize(1)
        assertThat(faireProduct.images.single().token).isEqualTo(initialImage.token)
    }

    @Test
    fun `job pushes images when pushAllImages is true`() {
        val originalImageUrl = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findById(session, posProductId).imagesV2.single().externalUrl
        }

        // Modify the product images on Faire but not on Shopify
        replaceProductImages(
            listOf(
                Image(
                    url = "https://www.shopify.com/media-image-1.jpg",
                ),
                Image(
                    url = "https://www.shopify.com/media-image-2.jpg",
                ),
                Image(
                    url = "https://www.shopify.com/media-image-3.jpg",
                ),
            ),
        )

        val faireProductsBeforePush = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsBeforePush).hasSize(1)
        with(faireProductsBeforePush.single()) {
            assertThat(images).hasSize(3)
            assertThat(images)
                .extracting<String> { it.url }
                .containsExactly(
                    "https://www.shopify.com/media-image-1.jpg",
                    "https://www.shopify.com/media-image-2.jpg",
                    "https://www.shopify.com/media-image-3.jpg",
                )
        }

        // Push all Shopify images to Faire
        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                changeSet = null,
                pushAllImages = true,
            ),
        )

        // Verify the modification
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProductsAfterPush = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterPush).hasSize(1)
        with(faireProductsAfterPush.single()) {
            assertThat(images).hasSize(1)
            assertThat(images.single().url).isEqualTo(originalImageUrl)
        }
    }

    @Test
    fun `images from Faire-only options are preserved in product-level images during sync`() {
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        assertThat(faireProduct.options).hasSize(3)
        assertThat(faireProduct.images).hasSize(4)

        // Remove an option from Shopify, leaving a Faire-only option
        val shopifyProductWithFewerOptions = multiVariantShopifyProduct.copy(
            variants = multiVariantShopifyProduct.variants.take(2),
            images = multiVariantShopifyProduct.images.take(3),
        )
        shopifyClient.updateProduct(shopifyProductWithFewerOptions)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        // Verify the Faire-only option image is still present in the product-level images
        assertThat(updatedFaireProduct.options).hasSize(3)
        assertThat(updatedFaireProduct.images).hasSize(4)
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/option-0-image.jpg", // Option 0 image
            "https://www.shopify.com/option-1-image.jpg", // Option 1 image
            "https://www.shopify.com/option-2-image.jpg", // Faire-only option image
        )

        // Verify that the Faire-only option still has its image at the option level
        val faireOnlyOption = updatedFaireProduct.options.single { it.name == multiVariantShopifyProduct.variants[2].option1 }
        assertThat(faireOnlyOption.images).hasSize(1)
        assertThat(faireOnlyOption.images.single().url).isEqualTo("https://www.shopify.com/option-2-image.jpg")
    }

    @Test
    fun `images from Faire-only options are not duplicated if used by a matched option`() {
        val (multiVariantProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
        )
        val sharedImage = ShopifyImage(
            id = 201,
            src = "https://www.shopify.com/shared-image.jpg",
            variantIds = listOf(multiVariantProduct.variants[0].id!!, multiVariantProduct.variants[1].id!!),
        )
        val uniqueImage = ShopifyImage(
            id = 202,
            src = "https://www.shopify.com/unique-image.jpg",
            variantIds = listOf(multiVariantProduct.variants[2].id!!),
        )

        val multiVariantShopifyProduct = multiVariantProduct.copy(
            images = listOf(
                ShopifyImage(
                    id = 200,
                    src = "https://www.shopify.com/product-level-image.jpg",
                ),
                sharedImage,
                uniqueImage,
            ),
            variants = listOf(
                multiVariantProduct.variants[0].copy(imageId = sharedImage.id),
                multiVariantProduct.variants[1].copy(imageId = uniqueImage.id),
                multiVariantProduct.variants[2].copy(imageId = sharedImage.id),
            ),
        )
        shopifyClient.updateProduct(multiVariantShopifyProduct)

        // Pull product to Faire
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        assertThat(faireProduct.options).hasSize(3)
        assertThat(faireProduct.images).hasSize(3)
        assertThat(faireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/shared-image.jpg", // Shared image used by two options
            "https://www.shopify.com/unique-image.jpg", // Unique image for the third option
        )

        // Remove an option from Shopify, leaving a Faire-only option which uses the same image as a matched option
        val shopifyProductWithFewerOptions = multiVariantShopifyProduct.copy(
            variants = multiVariantShopifyProduct.variants.take(2),
            images = multiVariantShopifyProduct.images,
        )
        shopifyClient.updateProduct(shopifyProductWithFewerOptions)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        faireProductImagesChangedJobHandler.handle(
            job = FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = getPosProductIdForShopifyProduct(multiVariantShopifyProduct.id!!),
                pushAllImages = true,
            ),
        )

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        // Verify the Faire-only option image is only included in the product-level images once.
        assertThat(updatedFaireProduct.options).hasSize(3)
        assertThat(updatedFaireProduct.images).hasSize(3)
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/shared-image.jpg", // Shared image used by two options
            "https://www.shopify.com/unique-image.jpg", // Unique image for the third option
        )

        // Verify that the Faire-only option still has its image at the option level
        val faireOnlyOption = updatedFaireProduct.options.single { it.name == multiVariantShopifyProduct.variants[2].option1 }
        assertThat(faireOnlyOption.images).hasSize(1)
        assertThat(faireOnlyOption.images.single().url).isEqualTo("https://www.shopify.com/shared-image.jpg")
    }

    @Test
    fun `images shared by multiple Faire-only options are not duplicated in product-level images`() {
        val (multiVariantProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
        )

        val faireProductsAfterCreate = brandFaireInternalClient.getAllProducts(brandToken.id)
        val initialFaireProduct = faireProductsAfterCreate.single { it.name == multiVariantProduct.title }
        val faireProductToken = initialFaireProduct.token!!.toToken<PRODUCT>()

        assertThat(initialFaireProduct.options).hasSize(3)

        // Add images to product
        val productLevelImage = ShopifyImage(
            id = 300,
            src = "https://www.shopify.com/product-level-image.jpg",
        )
        val uniqueImage = ShopifyImage(
            id = 302,
            src = "https://www.shopify.com/matched-option-image.jpg",
            variantIds = listOf(multiVariantProduct.variants[0].id!!),
        )
        val sharedImage = ShopifyImage(
            id = 301,
            src = "https://www.shopify.com/shared-faire-only-image.jpg",
            variantIds = listOf(multiVariantProduct.variants[1].id!!, multiVariantProduct.variants[2].id!!),
        )

        val multiVariantProductWithOptionImages = multiVariantProduct.copy(
            images = listOf(productLevelImage, uniqueImage, sharedImage),
            variants = listOf(
                multiVariantProduct.variants[0].copy(imageId = uniqueImage.id),
                multiVariantProduct.variants[1].copy(imageId = sharedImage.id),
                multiVariantProduct.variants[2].copy(imageId = sharedImage.id),
            ),
        )
        shopifyClient.updateProduct(multiVariantProductWithOptionImages)

        // Pull product to Faire
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.token == faireProductToken.id }
        assertThat(faireProduct.options).hasSize(3)
        assertThat(faireProduct.images).hasSize(3)
        assertThat(faireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/matched-option-image.jpg", // First option image
            "https://www.shopify.com/shared-faire-only-image.jpg", // Shared image appears only once
        )

        val option1 = faireProduct.options.single { it.name == multiVariantProduct.variants[0].option1 }
        assertThat(option1.images.single().url).isEqualTo("https://www.shopify.com/matched-option-image.jpg")

        val option2 = faireProduct.options.single { it.name == multiVariantProduct.variants[1].option1 }
        assertThat(option2.images.single().url).isEqualTo("https://www.shopify.com/shared-faire-only-image.jpg")

        val option3 = faireProduct.options.single { it.name == multiVariantProduct.variants[2].option1 }
        assertThat(option3.images.single().url).isEqualTo("https://www.shopify.com/shared-faire-only-image.jpg")

        // Option images using the same image URL should still be unique
        val option2ImageToken = option2.images.single().token
        val option3ImageToken = option3.images.single().token
        assertThat(option2ImageToken).isNotEqualTo(option3ImageToken)

        // Remove the last 2 variants from Shopify, making these variants Faire-only options.
        val shopifyProductWithFewerOptions = multiVariantProductWithOptionImages.copy(
            variants = multiVariantProductWithOptionImages.variants.take(1),
            images = listOf(productLevelImage, uniqueImage),
        )
        shopifyClient.updateProduct(shopifyProductWithFewerOptions)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        faireProductImagesChangedJobHandler.handle(
            job = FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = getPosProductIdForShopifyProduct(multiVariantProduct.id!!),
                pushAllImages = true,
            ),
        )

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        // Verify the shared image among Faire-only options is only included once in product-level images
        assertThat(updatedFaireProduct.options).hasSize(3)
        assertThat(updatedFaireProduct.images).hasSize(3)
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/matched-option-image.jpg", // Matched option image
            "https://www.shopify.com/shared-faire-only-image.jpg", // Shared Faire-only image appears only once
        )

        // Verify that all three Faire-only options still have the shared image at the option level
        val updatedOption1 = updatedFaireProduct.options.single { it.name == multiVariantProduct.variants[0].option1 }
        assertThat(updatedOption1.images.single().url).isEqualTo("https://www.shopify.com/matched-option-image.jpg")

        val updatedOption2 = updatedFaireProduct.options.single { it.name == multiVariantProduct.variants[1].option1 }
        assertThat(updatedOption2.images.single().url).isEqualTo("https://www.shopify.com/shared-faire-only-image.jpg")

        val updatedOption3 = updatedFaireProduct.options.single { it.name == multiVariantProduct.variants[2].option1 }
        assertThat(updatedOption3.images.single().url).isEqualTo("https://www.shopify.com/shared-faire-only-image.jpg")
    }

    @Test
    fun `job pushes option images to Faire when option images are added`() {
        // Default product does not have variant-level images
        val (multiVariantProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
        )

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        // Add images to each variant
        shopifyClient.updateProduct(
            multiVariantProduct.copy(
                images = listOf(
                    ShopifyImage(
                        id = 101,
                        src = "https://www.shopify.com/option-0-image.jpg",
                        variantIds = listOf(multiVariantProduct.variants[0].id!!),
                    ),
                    ShopifyImage(
                        id = 102,
                        src = "https://www.shopify.com/option-1-image.jpg",
                        variantIds = listOf(multiVariantProduct.variants[1].id!!),
                    ),
                    ShopifyImage(
                        id = 103,
                        src = "https://www.shopify.com/option-2-image.jpg",
                        variantIds = listOf(multiVariantProduct.variants[2].id!!),
                    ),
                ),
                variants = multiVariantProduct.variants.mapIndexed { index, variant ->
                    variant.copy(imageId = (101 + index).toLong())
                },
            ),
        )

        // Pull the image changes
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        assertThat(updatedFaireProduct.images).hasSize(3)
        assertThat(updatedFaireProduct.images)
            .extracting<String> { it.url }
            .contains(
                "https://www.shopify.com/option-0-image.jpg",
                "https://www.shopify.com/option-1-image.jpg",
                "https://www.shopify.com/option-2-image.jpg",
            )

        var index = 0
        // Need to sort by image url for deterministic ordering
        assertThat(updatedFaireProduct.options.sortedBy { it.images.single().url }).allSatisfy { option ->
            assertThat(option.images).hasSize(1)
            assertThat(option.images.single().url).isEqualTo("https://www.shopify.com/option-${index++}-image.jpg")
        }
    }

    @Test
    fun `job pushes option images to Faire when option image is changed`() {
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        // Set the product variant image to a different, existing image on the product.
        val updatedVariant = multiVariantShopifyProduct.variants.first().copy(
            imageId = multiVariantShopifyProduct.images.first().id,
        )
        shopifyClient.updateProduct(
            multiVariantShopifyProduct.copy(
                variants = listOf(updatedVariant) + multiVariantShopifyProduct.variants.drop(1),
            ),
        )

        // Pull the image changes
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.name == multiVariantShopifyProduct.title }

        assertThat(updatedFaireProduct.images).hasSize(4)
        assertThat(updatedFaireProduct.images)
            .extracting<String> { it.url }
            .containsExactly(
                "https://www.shopify.com/product-level-image.jpg",
                "https://www.shopify.com/option-0-image.jpg",
                "https://www.shopify.com/option-1-image.jpg",
                "https://www.shopify.com/option-2-image.jpg",
            )

        val updatedFaireOption = updatedFaireProduct.options.single { it.name == updatedVariant.option1 }
        assertThat(updatedFaireOption.images).hasSize(1)
        assertThat(updatedFaireOption.images.single().url).isEqualTo("https://www.shopify.com/product-level-image.jpg")
    }

    @Test
    fun `job pushes option images to Faire when option images are removed`() {
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        // assert that faire product has images
        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val initialFaireProduct = initialFaireProducts.single { it.name == multiVariantShopifyProduct.title }
        assertThat(initialFaireProduct.images).hasSize(4)
        assertThat(initialFaireProduct.options).allSatisfy { option ->
            assertThat(option.images).hasSize(1)
        }

        // Remove images from options
        shopifyClient.updateProduct(
            multiVariantShopifyProduct.copy(
                variants = multiVariantShopifyProduct.variants.map { variant ->
                    variant.copy(imageId = null)
                },
            ),
        )

        // Pull the image changes
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        // Verify the options no longer have images
        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.name == multiVariantShopifyProduct.title }

        assertThat(updatedFaireProduct.images).hasSize(4)
        assertThat(updatedFaireProduct.options).allSatisfy { option ->
            assertThat(option.images).isEmpty()
        }
    }

    @Test
    fun `images that do not have status READY are not pushed to Faire`() {
        val posImageIds = transactor.callPrimary { session ->
            val readyImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/ready-image.jpg",
                externalUrl = "https://www.shopify.com/ready-image.jpg",
                externalId = "123",
                status = Status.READY,
            )

            val processingImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/processing-image.jpg",
                externalUrl = "https://www.shopify.com/processing-image.jpg",
                externalId = "456",
                status = Status.NOT_READY,
            )

            val failedImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/failed-image.jpg",
                externalUrl = "https://www.shopify.com/failed-image.jpg",
                externalId = "789",
                status = Status.FAILED,
            )

            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.imagesV2 = mutableListOf(readyImage, processingImage, failedImage)
            session.update(dbPosProduct)

            listOf(readyImage.id, processingImage.id, failedImage.id)
        }

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        for (posImageId in posImageIds) {
            imagesChangeSet.trackAddedItem(posImageId)
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val faireProduct = faireProducts.single()

        // Only the READY image should be imported
        assertThat(faireProduct.images).hasSize(1)
        assertThat(faireProduct.images.single().url).isEqualTo("https://www.shopify.com/ready-image.jpg")
    }

    @Test
    fun `images with a null external URL are not pushed to Faire`() {
        val posImageIds = transactor.callPrimary { session ->
            val validImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/valid-image.jpg",
                externalUrl = "https://www.shopify.com/valid-image.jpg",
                externalId = "123",
                status = Status.READY,
            )

            val nullUrlImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/null-url-image.jpg",
                externalUrl = null,
                externalId = "456",
                status = Status.READY,
            )

            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.imagesV2 = mutableListOf(validImage, nullUrlImage)
            session.update(dbPosProduct)

            listOf(validImage.id, nullUrlImage.id)
        }

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        for (posImageId in posImageIds) {
            imagesChangeSet.trackAddedItem(posImageId)
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = buildJob(imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken images on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val faireProduct = faireProducts.single()

        // Only the image with a non-null external URL should be imported
        assertThat(faireProduct.images).hasSize(1)
        assertThat(faireProduct.images.single().url).isEqualTo("https://www.shopify.com/valid-image.jpg")
    }

    @Test
    fun `option images that are not READY or have null external URL are not pushed to Faire`() {
        val multiVariantProduct = setupShopifyProductWithVariantImages()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        // Add invalid images to product options
        val productChangeSetResult = buildProductChangeSetWithInvalidOptionImages(multiVariantProduct)

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = productChangeSetResult.posProductId,
                changeSet = productChangeSetResult.changeSet,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product ${faireProductToken.id} images on Faire.")

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.doesNotContain(
            "https://www.shopify.com/not-ready-option-image.jpg",
        )

        val productOptionWithNotReadyImage = updatedFaireProduct.options.single {
            it.name == productChangeSetResult.notReadyImageOptionName
        }
        assertThat(productOptionWithNotReadyImage.images).isEmpty()

        val productOptionWithNullImageUrl = updatedFaireProduct.options.single {
            it.name == productChangeSetResult.nullUrlImageOptionName
        }
        assertThat(productOptionWithNullImageUrl.images).isEmpty()
    }

    @Test
    fun `product-level images from unmatched options are not imported to Faire`() {
        // TODO(FD-287914): Enable variant sync for this test once we can handle manually unmatched options.

        // Create a multi-variant product without any option images
        val (multiVariantProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
        )

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        assertThat(faireProduct.options).hasSize(3)
        val productLevelImage = faireProduct.images.first()

        // Unmatch one of the options so it exists on Faire but isn't matched to Shopify
        val optionToUnmatch = faireProduct.options.single { it.name == multiVariantProduct.variants[2].option1 }

        unmatchProductOption(optionToUnmatch.token!!.toToken())
        automaticProductOptionMatchingTestHelper.assertThatFaireProductOptionIsNotMatched(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            faireProductOptionToken = optionToUnmatch.token!!.toToken(),
        )

        // Disable automatic product matching so that the option does not get re-matched in the next sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.disableAutomaticProductMatching()
            session.update(dbBrandLink)
        }

        // Add an image to the unmatched option on Shopify
        val newOptionImage = ShopifyImage(
            id = 888,
            src = "https://www.shopify.com/unmatched-option-new-image.jpg",
            variantIds = listOf(multiVariantProduct.variants.last().id!!),
        )
        val updatedProduct = multiVariantProduct.copy(
            images = multiVariantProduct.images + listOf(newOptionImage),
            variants = multiVariantProduct.variants.dropLast(1) + listOf(
                multiVariantProduct.variants.last().copy(
                    imageId = newOptionImage.id,
                ),
            ),
        )
        shopifyClient.updateProduct(updatedProduct)

        // Pull the changes from Shopify
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        automaticProductOptionMatchingTestHelper.assertThatFaireProductOptionIsNotMatched(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            faireProductOptionToken = optionToUnmatch.token!!.toToken(),
        )

        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        // Should still have only 1 product-level image
        assertThat(updatedFaireProduct.images).hasSize(1)
        assertThat(updatedFaireProduct.images.single().url).isEqualTo(productLevelImage.url)

        // Verify the Faire product still has all 3 options (unmatched option still exists on Faire)
        assertThat(updatedFaireProduct.options).hasSize(3)

        // Verify that the unmatched option's image is not included in the option-level images
        val unmatchedOption = updatedFaireProduct.options.single { it.token == optionToUnmatch.token }
        assertThat(unmatchedOption.images).isEmpty()
    }

    @Test
    fun `product-level images from multiple unmatched options are not imported to Faire`() {
        // TODO(FD-287914): Enable variant sync for this test once we can handle manually unmatched options.
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        assertThat(faireProduct.options).hasSize(3)
        assertThat(faireProduct.images).hasSize(4) // 1 product-level + 3 option images
        assertThat(faireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/option-0-image.jpg", // Option 0 image
            "https://www.shopify.com/option-1-image.jpg", // Option 1 image
            "https://www.shopify.com/option-2-image.jpg", // Option 2 image
        )

        // Unmatch two of the three options so their images should be excluded
        val optionsToUnmatch = faireProduct.options
            .filter { it.name in setOf(multiVariantShopifyProduct.variants[1].option1, multiVariantShopifyProduct.variants[2].option1) }
            .sortedBy { it.name }

        for (option in optionsToUnmatch) {
            unmatchProductOption(option.token!!.toToken())
            automaticProductOptionMatchingTestHelper.assertThatFaireProductOptionIsNotMatched(
                brandLinkId = brandsPosTester.getBrandLinkId(),
                faireProductOptionToken = option.token!!.toToken(),
            )
        }

        // Disable automatic product matching so that the options do not get re-matched in the next sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.disableAutomaticProductMatching()
            session.update(dbBrandLink)
        }

        // Add new images to the unmatched options on Shopify to confirm they are not imported
        val newUnmatchedImage1 = ShopifyImage(
            id = 997,
            src = "https://www.shopify.com/new-unmatched-option-image-1.jpg",
            variantIds = listOf(multiVariantShopifyProduct.variants[1].id!!),
        )
        val newUnmatchedImage2 = ShopifyImage(
            id = 998,
            src = "https://www.shopify.com/new-unmatched-option-image-2.jpg",
            variantIds = listOf(multiVariantShopifyProduct.variants[2].id!!),
        )

        val updatedShopifyProduct = multiVariantShopifyProduct.copy(
            images = multiVariantShopifyProduct.images.take(2) + listOf(newUnmatchedImage1, newUnmatchedImage2),
            variants = listOf(
                multiVariantShopifyProduct.variants[0], // Keep first variant unchanged
                multiVariantShopifyProduct.variants[1].copy(imageId = newUnmatchedImage1.id),
                multiVariantShopifyProduct.variants[2].copy(imageId = newUnmatchedImage2.id),
            ),
        )
        shopifyClient.updateProduct(updatedShopifyProduct)

        // Pull the changes from Shopify
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        automaticProductOptionMatchingTestHelper.assertThatFaireProductOptionIsNotMatched(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            faireProductOptionToken = optionsToUnmatch[0].token!!.toToken(),
        )
        automaticProductOptionMatchingTestHelper.assertThatFaireProductOptionIsNotMatched(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            faireProductOptionToken = optionsToUnmatch[1].token!!.toToken(),
        )

        // Verify that the two unmatched options' images are not included in the product-level images
        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        assertThat(updatedFaireProduct.images).hasSize(4)
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/option-0-image.jpg", // Only the matched option's image
            "https://www.shopify.com/option-1-image.jpg", // Original unmatched option image gets retained on Faire
            "https://www.shopify.com/option-2-image.jpg", // Original unmatched option image gets retained on Faire
        )

        // Verify the Faire product still has all 3 options (unmatched ones still exist on Faire)
        assertThat(updatedFaireProduct.options).hasSize(3)
        val unmatchedOption1 = updatedFaireProduct.options.single { it.token == optionsToUnmatch[0].token }
        val unmatchedOption2 = updatedFaireProduct.options.single { it.token == optionsToUnmatch[1].token }
        assertThat(unmatchedOption1.images.single().url).isEqualTo("https://www.shopify.com/option-1-image.jpg")
        assertThat(unmatchedOption2.images.single().url).isEqualTo("https://www.shopify.com/option-2-image.jpg")
    }

    @Test
    fun `shared image between matched and unmatched options is still included in product-level images`() {
        // TODO(FD-287914): Enable variant sync for this test once we can handle manually unmatched options.

        // Create a product with 3 variants where 2 variants share the same image
        val (multiVariantProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
        )
        val sharedImage = ShopifyImage(
            id = 201,
            src = "https://www.shopify.com/shared-image.jpg",
            variantIds = listOf(multiVariantProduct.variants[0].id!!, multiVariantProduct.variants[1].id!!),
        )
        val uniqueImage = ShopifyImage(
            id = 202,
            src = "https://www.shopify.com/unique-image.jpg",
            variantIds = listOf(multiVariantProduct.variants[2].id!!),
        )

        val multiVariantShopifyProduct = multiVariantProduct.copy(
            images = listOf(
                ShopifyImage(
                    id = 200,
                    src = "https://www.shopify.com/product-level-image.jpg",
                ),
                sharedImage,
                uniqueImage,
            ),
            variants = listOf(
                multiVariantProduct.variants[0].copy(imageId = sharedImage.id),
                multiVariantProduct.variants[1].copy(imageId = sharedImage.id),
                multiVariantProduct.variants[2].copy(imageId = uniqueImage.id),
            ),
        )

        shopifyClient.updateProduct(multiVariantShopifyProduct)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        assertThat(faireProduct.options).hasSize(3)
        assertThat(faireProduct.images).hasSize(3)
        assertThat(faireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg",
            "https://www.shopify.com/shared-image.jpg",
            "https://www.shopify.com/unique-image.jpg",
        )

        // Unmatch the second option which shares an image with the first option
        val secondOption = faireProduct.options.single { it.name == multiVariantProduct.variants[1].option1 }
        unmatchProductOption(secondOption.token!!.toToken())
        automaticProductOptionMatchingTestHelper.assertThatFaireProductOptionIsNotMatched(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            faireProductOptionToken = secondOption.token!!.toToken(),
        )

        // Disable automatic product matching so that the option does not get re-matched in the next sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.disableAutomaticProductMatching()
            session.update(dbBrandLink)
        }

        // Add a new unique image to trigger image sync
        val newUniqueImage = ShopifyImage(
            id = 998,
            src = "https://www.shopify.com/new-unique-option-image.jpg",
            variantIds = listOf(multiVariantShopifyProduct.variants[2].id!!),
        )

        val updatedShopifyProduct = multiVariantShopifyProduct.copy(
            images = multiVariantShopifyProduct.images.take(2) + listOf(newUniqueImage),
            variants = listOf(
                multiVariantShopifyProduct.variants[0],
                multiVariantShopifyProduct.variants[1],
                multiVariantShopifyProduct.variants[2].copy(imageId = newUniqueImage.id),
            ),
        )
        shopifyClient.updateProduct(updatedShopifyProduct)

        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        // Verify that the shared image is still included because it's used by a matched option
        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }

        assertThat(updatedFaireProduct.images).hasSize(3)
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-level-image.jpg", // Product-level image
            "https://www.shopify.com/shared-image.jpg", // Still included because first option (matched) uses it
            "https://www.shopify.com/new-unique-option-image.jpg", // Third option image got updated
        )

        // Verify that the first option (matched) still has the shared image
        val firstOption = updatedFaireProduct.options.single { it.name == multiVariantShopifyProduct.variants[0].option1 }
        assertThat(firstOption.images).hasSize(1)
        assertThat(firstOption.images.single().url).isEqualTo("https://www.shopify.com/shared-image.jpg")

        // Verify that the second option (unmatched) also has the shared image at option level
        val unmatchedSecondOption = updatedFaireProduct.options.single { it.token == secondOption.token }
        assertThat(unmatchedSecondOption.images).hasSize(1)
        assertThat(unmatchedSecondOption.images.single().url).isEqualTo("https://www.shopify.com/shared-image.jpg")

        // Verify that the third option has its image updated
        val thirdOption = updatedFaireProduct.options.single { it.name == multiVariantShopifyProduct.variants[2].option1 }
        assertThat(thirdOption.images).hasSize(1)
        assertThat(thirdOption.images.single().url).isEqualTo("https://www.shopify.com/new-unique-option-image.jpg")
    }

    @Test
    fun `only options with image changes are included in update request`() {
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val multiVariantFaireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }

        val firstOptionToken = multiVariantFaireProduct.options.single { it.name == multiVariantShopifyProduct.variants[0].option1 }.token
        val thirdOptionToken = multiVariantFaireProduct.options.single { it.name == multiVariantShopifyProduct.variants[2].option1 }.token

        // Clear any previous update requests
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)

        // Update only the first and third variants with new images, leaving the second unchanged
        val newImage1 = ShopifyImage(
            id = 777,
            src = "https://www.shopify.com/new-option-1-image.jpg",
            variantIds = listOf(multiVariantShopifyProduct.variants[0].id!!), // First variant
        )
        val newImage3 = ShopifyImage(
            id = 888,
            src = "https://www.shopify.com/new-option-3-image.jpg",
            variantIds = listOf(multiVariantShopifyProduct.variants[2].id!!), // Third variant
        )

        val updatedProduct = multiVariantShopifyProduct.copy(
            images = multiVariantShopifyProduct.images.take(3) + listOf(newImage1, newImage3),
            variants = listOf(
                multiVariantShopifyProduct.variants[0].copy(imageId = newImage1.id), // Changed: first variant
                multiVariantShopifyProduct.variants[1], // Unchanged: second variant keeps same image
                multiVariantShopifyProduct.variants[2].copy(imageId = newImage3.id), // Changed: third variant
            ),
        )

        shopifyClient.updateProduct(updatedProduct)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        // Verify that only the options with image changes are included in the update request
        val updateRequest = takeLastUpdateProductRequest()

        assertThat(updateRequest.product!!.options).hasSize(2)
        val options = updateRequest.product!!.options

        val option1 = options.firstOrNull { option -> option.token == firstOptionToken }
        assertThat(option1).isNotNull()
        with(option1!!) {
            assertThat(token).isEqualTo(firstOptionToken)
            assertThat(images).hasSize(1)
            assertThat(images.single().url).isEqualTo("https://www.shopify.com/new-option-1-image.jpg")
            assertThat(updateMask!!.paths).containsExactly("images")
        }

        val option3 = options.firstOrNull { option -> option.token == thirdOptionToken }
        assertThat(option3).isNotNull()
        with(option3!!) {
            assertThat(token).isEqualTo(thirdOptionToken)
            assertThat(images).hasSize(1)
            assertThat(images.single().url).isEqualTo("https://www.shopify.com/new-option-3-image.jpg")
            assertThat(updateMask!!.paths).containsExactly("images")
        }
    }

    @Test
    fun `job is skipped when only unmatched options have image changes`() {
        // Create a multi-variant product with option images
        val multiVariantShopifyProduct = setupShopifyProductWithVariantImages()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == multiVariantShopifyProduct.title }

        assertThat(faireProduct.options).hasSize(3)
        assertThat(faireProduct.images).hasSize(4)

        // Unmatch one of the product options
        val optionToUnmatch = faireProduct.options.last()
        unmatchProductOption(optionToUnmatch.token!!.toToken())

        // Create a changeset that simulates image changes only to the unmatched option
        val changeSet = transactor.callPrimary { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
                addEq(posProduct.external_id, multiVariantShopifyProduct.id.toString())
            }.uniqueResult()!!

            val dbUnmatchedOption = dbPosProduct.options.single { it.name == optionToUnmatch.name }
            val dbMatchedOption = dbPosProduct.options.first { it.name != optionToUnmatch.name }

            // Add image from option 1 to the unmatched option
            val dbPosImage = dbMatchedOption.imagesV2.single()

            val unmatchedOptionImageChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
            unmatchedOptionImageChangeSet.trackRemovedAllItems(dbUnmatchedOption.imagesV2.map { it.id })
            unmatchedOptionImageChangeSet.trackAddedItem(dbPosImage.id)
            dbUnmatchedOption.setSingleImageV2(session, dbPosImage)

            val optionCollectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
            optionCollectionChangeSet.trackUpdatedItem(
                dbUnmatchedOption.id,
                unmatchedOptionImageChangeSet.toChangeSet(DbPosProductOption::imagesV2),
            )

            val productChangeSet = MutableChangeSet()
            productChangeSet += optionCollectionChangeSet.toChangeSet(DbPosProduct::options)
            productChangeSet
        }

        val jobRun = faireProductImagesChangedJobHandler.handle(
            job = FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = getPosProductIdForShopifyProduct(multiVariantShopifyProduct.id!!),
                changeSet = changeSet,
                pushAllImages = false,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Update mask is empty, no image changes to push")
    }

    @Test
    fun `product-level images are preserved when no options have images`() {
        // Create a product with only product-level images (no option images)
        val productWithNoOptionLevelImages = TestShopifyProducts.buildValidShopifyProduct(productId = 345, numberOfVariants = 2).copy(
            images = listOf(
                ShopifyImage(
                    id = 201,
                    src = "https://www.shopify.com/product-only-image-1.jpg",
                ),
                ShopifyImage(
                    id = 202,
                    src = "https://www.shopify.com/product-only-image-2.jpg",
                ),
            ),
        )
        shopifyClient.addProduct(productWithNoOptionLevelImages)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val faireProduct = faireProducts.single { it.name == productWithNoOptionLevelImages.title }
        val faireProductToken = faireProduct.token!!.toToken<PRODUCT>()

        // Verify all product-level images are preserved since none belong to options
        assertThat(faireProduct.images).hasSize(2)
        assertThat(faireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-only-image-1.jpg",
            "https://www.shopify.com/product-only-image-2.jpg",
        )

        // Trigger image sync job to ensure filtering doesn't affect product-only images
        val posProductId = getPosProductIdForShopifyProduct(productWithNoOptionLevelImages.id!!)
        val jobRun = faireProductImagesChangedJobHandler.handle(
            FaireProductImagesChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                changeSet = buildProductImageChangeSet(),
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        // Verify images are still preserved after sync
        val updatedFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val updatedFaireProduct = updatedFaireProducts.single { it.token == faireProductToken.id }
        assertThat(updatedFaireProduct.images).hasSize(2)
        assertThat(updatedFaireProduct.images).extracting<String> { it.url }.containsExactly(
            "https://www.shopify.com/product-only-image-1.jpg",
            "https://www.shopify.com/product-only-image-2.jpg",
        )
    }

    private fun unmatchProductOption(productOptionToken: Token<PRODUCT_OPTION>) {
        brandsPosTester.matchSingle(
            productOptionToken = productOptionToken,
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.UNMATCHED,
        )
    }

    private fun takeLastUpdateProductRequest(): UpdateProductRequest {
        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(requests).isNotEmpty()
        return requests.last()
    }

    private fun replaceProductImages(images: List<Image>) {
        val existingImages = images.filter { it.token != null }
        val createdImages = productImageCreator.createImagesForProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = productToken,
            images = images.filter { it.token == null },
        )
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(images = existingImages + createdImages)
        }
    }

    private fun setupSingleProduct() {
        shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        // Create product on Faire via CreateFaireBrandProductJobHandler
        brandsPosTester.runShopifyProductPullTasks()

        val faireInternalProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        productToken = faireInternalProducts.single().token!!.toToken()
        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!

            posProductId = dbPosProduct.id
        }
    }

    private fun setupShopifyProductWithVariantImages(): ShopifyProduct {
        val (shopifyProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
        )

        val multiVariantShopifyProduct = shopifyProduct.copy(
            images = listOf(
                ShopifyImage(
                    id = 101,
                    src = "https://www.shopify.com/product-level-image.jpg",
                ),
                ShopifyImage(
                    id = 102,
                    src = "https://www.shopify.com/option-0-image.jpg",
                    variantIds = listOf(shopifyProduct.variants[0].id!!),
                ),
                ShopifyImage(
                    id = 103,
                    src = "https://www.shopify.com/option-1-image.jpg",
                    variantIds = listOf(shopifyProduct.variants[1].id!!),
                ),
                ShopifyImage(
                    id = 104,
                    src = "https://www.shopify.com/option-2-image.jpg",
                    variantIds = listOf(shopifyProduct.variants[2].id!!),
                ),
            ),
            variants = shopifyProduct.variants.mapIndexed { index, variant ->
                variant.copy(imageId = (102 + index).toLong())
            },
        )
        shopifyClient.updateProduct(multiVariantShopifyProduct)

        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        return multiVariantShopifyProduct
    }

    private fun buildJob(
        changeSet: ChangeSet = buildProductImageChangeSet(),
    ): FaireProductImagesChangedJob {
        return FaireProductImagesChangedJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = changeSet,
        )
    }

    private fun buildProductImageChangeSet(): ChangeSet {
        val posImageId = transactor.callPrimary { session ->
            PosProductQueries.findById(session, posProductId).imagesV2.single().id
        }

        val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
        imagesChangeSet.trackAddedItem(posImageId)

        return imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)
    }

    private fun buildProductChangeSetWithInvalidOptionImages(
        multiVariantProduct: ShopifyProduct,
    ): ProductChangeSetResult {
        return transactor.callPrimary { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
                addEq(posProduct.external_id, multiVariantProduct.id.toString())
            }.uniqueResult()!!

            val dbPosProductOptionWithNotReadyImage = dbPosProduct.options.single { it.name == multiVariantProduct.variants[0].option1 }
            val dbPosProductOptionWithNullImageUrl = dbPosProduct.options.single { it.name == multiVariantProduct.variants[1].option1 }

            // Create NOT_READY product image
            val notReadyOptionImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/not-ready-option-image.jpg",
                externalUrl = "https://www.shopify.com/not-ready-option-image.jpg",
                externalId = "123",
                status = Status.NOT_READY,
            )

            // Create image with a null external url
            val nullUrlOptionImage = DbPosImageV2.Factory.create(
                session = session,
                sourceUrl = "https://www.shopify.com/null-url-image.jpg",
                externalUrl = null,
                externalId = "456",
                status = Status.READY,
            )

            dbPosProduct.imagesV2 += listOf(notReadyOptionImage, nullUrlOptionImage)
            dbPosProductOptionWithNotReadyImage.imagesV2 = mutableListOf(notReadyOptionImage)
            dbPosProductOptionWithNullImageUrl.imagesV2 = mutableListOf(nullUrlOptionImage)

            session.update(dbPosProductOptionWithNotReadyImage)
            session.update(dbPosProductOptionWithNullImageUrl)
            session.update(dbPosProduct)

            // Build change set for product
            val notReadyOptionImageChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
            notReadyOptionImageChangeSet.trackAddedItem(notReadyOptionImage.id)

            val nullUrlOptionImageChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
            nullUrlOptionImageChangeSet.trackAddedItem(nullUrlOptionImage.id)

            val optionCollectionChangeSet = MutableCollectionChangeSet.create<Id<DbPosProductOption>>()
            optionCollectionChangeSet.trackUpdatedItem(
                dbPosProductOptionWithNotReadyImage.id,
                notReadyOptionImageChangeSet.toChangeSet(DbPosProductOption::imagesV2),
            )
            optionCollectionChangeSet.trackUpdatedItem(
                dbPosProductOptionWithNullImageUrl.id,
                nullUrlOptionImageChangeSet.toChangeSet(DbPosProductOption::imagesV2),
            )

            val imagesChangeSet = MutableCollectionChangeSet.create<Id<DbPosImageV2>>()
            imagesChangeSet.trackAddedItem(notReadyOptionImage.id)

            val productChangeSet = MutableChangeSet()
            productChangeSet += optionCollectionChangeSet.toChangeSet(DbPosProduct::options)
            productChangeSet += imagesChangeSet.toChangeSet(DbPosProduct::imagesV2)

            ProductChangeSetResult(
                posProductId = dbPosProduct.id,
                changeSet = productChangeSet,
                notReadyImageOptionName = dbPosProductOptionWithNotReadyImage.name!!,
                nullUrlImageOptionName = dbPosProductOptionWithNullImageUrl.name!!,
            )
        }
    }

    private data class ProductChangeSetResult(
        val posProductId: Id<DbPosProduct>,
        val changeSet: ChangeSet,
        val notReadyImageOptionName: String,
        val nullUrlImageOptionName: String,
    )

    private fun getPosProductIdForShopifyProduct(
        shopifyProductId: Long,
    ): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
                addEq(posProduct.external_id, shopifyProductId.toString())

                project(posProduct.id)
            }.uniqueResult()!!
        }
    }
}
