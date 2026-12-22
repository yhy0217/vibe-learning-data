package com.faire.video.product_based_collections

import com.faire.TestHomeResourceModule
import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isServiceException
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.BackendProductImageSelector.selectProductImage
import com.faire.product.getProduct
import com.faire.product_based_collections.ProductBasedCollectionQueries
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_based_collections.deleteProductBasedCollection
import com.faire.product_based_collections.getBrandProductBasedCollection
import com.faire.product_based_collections.getRetailerProductBasedCollection
import com.faire.product_based_collections.updateProductBasedCollection
import com.faire.product_based_collections.uploadProductBasedCollectionVideo
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionVideo
import com.faire.proto.data.Video
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.FaireBackendTestRule
import com.faire.test.RunJobs
import com.faire.users.AbstractUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.maker_editor.MakerEditorUserTester
import com.faire.video.TestVideoLifecycleManager
import com.faire.video.TestVideosModule
import com.faire.video.VideoModule
import com.faire.video.settings.VideoSetting
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionApiVideoTest {
    @get:Rule
    val rule = FaireBackendTestRule.Builder()
        .extraModules(TestVideosModule, TestHomeResourceModule)
        .addOverrideModules(
            VideoModule,
        )
        .build()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testScenarioFactory: ProductBasedCollectionVideoTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBasedCollectionTestUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var videoLifecycleManagerFactory: TestVideoLifecycleManager.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var otherBrandUser: BrandUserTester
    private lateinit var otherBrand: Brand
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var makerEditorUser: MakerEditorUserTester
    private lateinit var loggedOutUser: AnonymousUserTester
    private lateinit var productEventTemplate: ProductEvent
    private lateinit var productOptionEventTemplate: ProductOptionEvent

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        brand = testScenario.brand
        otherBrandUser = testScenario.otherBrandUser
        otherBrand = testScenario.otherBrand
        retailerUser = testScenario.retailer
        makerEditorUser = testScenario.makerEditor
        loggedOutUser = testScenario.loggedOutUser
        productEventTemplate = testScenario.productEventTemplate
        productOptionEventTemplate = testScenario.productOptionEventTemplate
        settingsMutator.writeSingleValue(VideoSetting.VIDEO_MAX_FILE_SIZE_BYTES, 2_000_000_000)
    }

    @Test
    @RunJobs
    fun `brand can upload a new video`() {
        val productBasedCollection = createProductBasedCollection(brandUser)
        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(owningUser = brandUser)
        assertThat(productBasedCollectionVideo.productBasedCollectionToken).isNull()
        assertThat(productBasedCollectionVideo.video).isNotNull()
        assertThat(productBasedCollectionVideo.token).startsWith("pbcv_")
        assertThat(productBasedCollectionVideo.state).isEqualTo(ProductBasedCollectionVideo.State.LOADING)

        // Since the video was not associated with any collection, nothing is returned when querying for videos
        // for a brand's product based collection
        val videosOnBrandView = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token)
        assertThat(videosOnBrandView).isEmpty()

        val videosOnRetailerView = getRetailerVideos(retailerUser, productBasedCollection.token)
        assertThat(videosOnRetailerView).isEmpty()
    }

    @Test
    @RunJobs
    fun `brand can create product based collection with video`() {
        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(brandUser)

        clock.advance(Duration.ofMinutes(1))
        finishProcessingProductBasedCollectionVideo(brandUser, productBasedCollectionVideo)

        val productBasedCollection = createProductBasedCollection(
            owningUser = brandUser,
            productBasedCollectionVideo = productBasedCollectionVideo,
        )
        with(productBasedCollection.productBasedCollectionVideos.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo.token)
            assertThat(video!!.token).isEqualTo(productBasedCollectionVideo.video!!.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.PUBLISHED)
        }
    }

    @Test
    @RunJobs
    fun `brand can update product based collection with video`() {
        val productBasedCollection = createProductBasedCollection(brandUser)
        assertThat(productBasedCollection.productBasedCollectionVideos).isEmpty()

        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(brandUser)

        clock.advance(Duration.ofMinutes(1))
        finishProcessingProductBasedCollectionVideo(brandUser, productBasedCollectionVideo)

        val updatedProductBasedCollection = updateProductBasedCollection(
            owningUser = brandUser,
            productBasedCollection = productBasedCollection,
            productBasedCollectionVideo = productBasedCollectionVideo,
        )
        with(updatedProductBasedCollection.productBasedCollectionVideos.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo.token)
            assertThat(video!!.token).isEqualTo(productBasedCollectionVideo.video!!.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.PUBLISHED)
        }
    }

    @Test
    @RunJobs
    fun `brand and retailers can view correct videos according to video state`() {
        val lifecycleManager = videoLifecycleManagerFactory.create(brandUser)
        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(brandUser)
        val productBasedCollectionVideoToken = productBasedCollectionVideo.token
        val videoToken = productBasedCollectionVideo.video!!.token!!
        val productBasedCollection = createProductBasedCollection(
            owningUser = brandUser,
            productBasedCollectionVideo = productBasedCollectionVideo,
        )
        val videoBrandView1 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token).single()
        with(videoBrandView1) {
            assertThat(token).isEqualTo(productBasedCollectionVideoToken)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.LOADING)
        }
        with(videoBrandView1.video!!) {
            assertThat(token).isEqualTo(videoToken)
            assertThat(state).isEqualTo(Video.State.WAITING_FOR_UPLOAD)
        }

        val videosRetailerView1 = getRetailerVideos(retailerUser, productBasedCollection.token)
        assertThat(videosRetailerView1).isEmpty()

        // Advance video state to PROCESSING
        clock.advance(2, TimeUnit.MINUTES)
        lifecycleManager.completeUpload(videoToken)
        clock.advance(30, TimeUnit.SECONDS)
        lifecycleManager.startProcessing(videoToken)

        val videoBrandView2 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token).single()
        with(videoBrandView2) {
            assertThat(token).isEqualTo(productBasedCollectionVideoToken)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.LOADING)
        }
        with(videoBrandView2.video!!) {
            assertThat(token).isEqualTo(videoToken)
            assertThat(state).isEqualTo(Video.State.PROCESSING)
        }

        val videosRetailerView2 = getRetailerVideos(retailerUser, productBasedCollection.token)
        assertThat(videosRetailerView2).isEmpty()

        // Advance video state to PROCESSED
        clock.advance(5, TimeUnit.MINUTES)
        lifecycleManager.finishProcessing(videoToken)

        val videoBrandView3 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token).single()
        with(videoBrandView3) {
            assertThat(token).isEqualTo(productBasedCollectionVideoToken)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.PUBLISHED)
        }
        with(videoBrandView3.video!!) {
            assertThat(token).isEqualTo(videoToken)
            assertThat(state).isEqualTo(Video.State.PROCESSED)
        }

        val videoRetailerView3 = getRetailerVideos(retailerUser, productBasedCollection.token).single()
        with(videoRetailerView3) {
            assertThat(token).isEqualTo(videoToken)
            assertThat(state).isEqualTo(Video.State.PROCESSED)
        }
    }

    @Test
    @RunJobs
    fun `brand uploads video that ends with error in transcoding and retailer does not view any video`() {
        val productBasedCollection = createProductBasedCollectionWithPublishedVideo(brandUser)

        // Retailer views a video
        val videosOnRetailerView = getRetailerVideos(retailerUser, productBasedCollection.token)
        with(videosOnRetailerView.single()) {
            assertThat(token).isEqualTo(productBasedCollection.productBasedCollectionVideos.single().video!!.token)
        }

        val productBasedCollectionVideoEndWithError = uploadProductBasedCollectionVideo(brandUser)
        updateProductBasedCollection(
            owningUser = brandUser,
            productBasedCollection = productBasedCollection,
            productBasedCollectionVideo = productBasedCollectionVideoEndWithError,
        )
        val videoLifecycleManager = videoLifecycleManagerFactory.create(brandUser)
        videoLifecycleManager.advanceThroughToState(
            productBasedCollectionVideoEndWithError.video!!.token!!,
            Video.State.PROCESSING_FAILED,
        )

        // Brand can view the video in ERROR state
        val videosOnBrandView = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token)
        with(videosOnBrandView.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideoEndWithError.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.ERROR)
        }

        // Retailer cannot view any video
        val newVideosOnRetailerView = getRetailerVideos(retailerUser, productBasedCollection.token)
        assertThat(newVideosOnRetailerView).isEmpty()
    }

    @Test
    @RunJobs
    fun `video for product based collection does not go back to previously published video after a deletion`() {
        val productBasedCollection = createProductBasedCollectionWithPublishedVideo(brandUser)
        clock.advance(Duration.ofMinutes(1))

        val productBasedCollectionVideo2 = updateProductBasedCollectionWithNewPublishedVideo(
            brandUser,
            productBasedCollection,
        )

        // Brand and retailer view the second video
        val videosOnBrandViewBeforeDelete = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token)
        with(videosOnBrandViewBeforeDelete.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo2.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.PUBLISHED)
        }
        val videosOnRetailerViewBeforeDelete = getRetailerVideos(retailerUser, productBasedCollection.token)
        with(videosOnRetailerViewBeforeDelete.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo2.video!!.token)
            assertThat(state).isEqualTo(Video.State.PROCESSED)
        }

        // Video is removed
        updateProductBasedCollection(brandUser, productBasedCollection, listOf())

        // Brand and retailer cannot view any video for the collection
        val videosOnBrandViewAfterDelete = getBrandProductBasedCollectionVideos(
            brandUser,
            productBasedCollection.token!!,
        )
        assertThat(videosOnBrandViewAfterDelete).isEmpty()
        val videosOnRetailerViewAfterDelete = getRetailerVideos(retailerUser, productBasedCollection.token)
        assertThat(videosOnRetailerViewAfterDelete).isEmpty()
    }

    @Test
    @RunJobs
    fun `correct video is deleted when brand has two collections with videos`() {
        val productBasedCollection1 = createProductBasedCollectionWithPublishedVideo(brandUser)
        clock.advance(Duration.ofMinutes(1))

        val productBasedCollection2 = createProductBasedCollectionWithPublishedVideo(brandUser)

        updateProductBasedCollection(brandUser, productBasedCollection2, productBasedCollectionVideos = listOf())

        // Brand and retailer cannot view the video for the second collection
        val brandVideosForCollection2 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection2.token!!)
        assertThat(brandVideosForCollection2).isEmpty()
        val retailerVideosForCollection2 = getRetailerVideos(retailerUser, productBasedCollection2.token!!)
        assertThat(retailerVideosForCollection2).isEmpty()

        // Brand and retailer can still view the first collection video
        val productBasedCollectionVideo = productBasedCollection1.productBasedCollectionVideos.single()
        val brandVideosForCollection1 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection1.token!!)
        with(brandVideosForCollection1.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.PUBLISHED)
        }
        val retailerVideosForCollection1 = getRetailerVideos(retailerUser, productBasedCollection1.token!!)
        with(retailerVideosForCollection1.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo.video!!.token)
            assertThat(state).isEqualTo(Video.State.PROCESSED)
        }
    }

    @Test
    @RunJobs
    fun `correct videos are deleted when collection is deleted`() {
        val productBasedCollectionToDelete = createProductBasedCollectionWithPublishedVideo(brandUser)
        val productBasedCollectionToKeep = createProductBasedCollectionWithPublishedVideo(brandUser)

        brandUser.deleteProductBasedCollection(productBasedCollectionToDelete.token!!.toToken())

        val deletedVideos = transactor.callReplicaReadOnly { session ->
            val pbcToDeleteToken = productBasedCollectionToDelete.token!!.toToken<PRODUCT_BASED_COLLECTION>()
            val pbcToDelete = ProductBasedCollectionQueries.findByToken(session, pbcToDeleteToken)
            ProductBasedCollectionVideoQueries.getVideosForProductBasedCollectionByStates(
                session,
                dbProductBasedCollection = pbcToDelete,
                states = listOf(ProductBasedCollectionVideo.State.DELETED),
            )
        }
        assertThat(deletedVideos.single().token.id)
            .isEqualTo(
                productBasedCollectionToDelete.productBasedCollectionVideos.single().token!!,
            )

        val brandCollectionVideosToKeep = getBrandProductBasedCollectionVideos(
            brandUser,
            productBasedCollectionToKeep.token!!,
        )
        with(brandCollectionVideosToKeep.single()) {
            assertThat(token).isEqualTo(productBasedCollectionToKeep.productBasedCollectionVideos.single().token)
        }
    }

    @Test
    @RunJobs
    fun `nothing happens when videos for a collection do not change on a product based collection update`() {
        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(brandUser)
        val productBasedCollection = createProductBasedCollection(
            owningUser = brandUser,
            state = ProductBasedCollectionState.DRAFT,
            productBasedCollectionVideo = productBasedCollectionVideo,
        )

        val brandCollectionVideos = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        with(brandCollectionVideos.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.LOADING)
        }

        // Only product based collection tokens are relevant when updating a collection
        val productBasedCollectionVideoForUpdate = ProductBasedCollectionVideo(token = productBasedCollectionVideo.token)
        updateProductBasedCollection(
            owningUser = brandUser,
            productBasedCollection = productBasedCollection,
            productBasedCollectionVideo = productBasedCollectionVideoForUpdate,
            state = ProductBasedCollectionState.PUBLISHED,
        )

        val brandCollectionVideosAfterUpdate = getBrandProductBasedCollectionVideos(
            brandUser,
            productBasedCollection.token!!,
        )
        assertThat(brandCollectionVideosAfterUpdate).isEqualTo(brandCollectionVideosAfterUpdate)
    }

    @Test
    @RunJobs
    fun `brand can replace videos for collection`() {
        val productBasedCollection = createProductBasedCollectionWithPublishedVideo(brandUser)
        val productBasedCollectionVideo = productBasedCollection.productBasedCollectionVideos.single()

        val brandCollectionVideos = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        assertThat(brandCollectionVideos.single().token).isEqualTo(productBasedCollectionVideo.token)
        val retailerVideos = getRetailerVideos(retailerUser, productBasedCollection.token!!)
        assertThat(retailerVideos.single().token).isEqualTo(productBasedCollectionVideo.video!!.token)

        val productBasedCollectionVideo2 = uploadProductBasedCollectionVideo(brandUser)
        finishProcessingProductBasedCollectionVideo(brandUser, productBasedCollectionVideo2)
        updateProductBasedCollection(brandUser, productBasedCollection, productBasedCollectionVideo2)

        val brandCollectionVideos2 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        assertThat(brandCollectionVideos2.single().token).isEqualTo(productBasedCollectionVideo2.token)
        val retailerVideos2 = getRetailerVideos(retailerUser, productBasedCollection.token!!)
        assertThat(retailerVideos2.single().token).isEqualTo(productBasedCollectionVideo2.video!!.token)
    }

    @Test
    @RunJobs
    fun `brand cannot replace video for collection if new video does not exist`() {
        val productBasedCollection = createProductBasedCollectionWithPublishedVideo(brandUser)
        val productBasedCollectionVideo = productBasedCollection.productBasedCollectionVideos.single()

        val brandCollectionVideos = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        assertThat(brandCollectionVideos.single().token).isEqualTo(productBasedCollectionVideo.token)
        val retailerVideos = getRetailerVideos(retailerUser, productBasedCollection.token!!)
        assertThat(retailerVideos.single().token).isEqualTo(productBasedCollectionVideo.video!!.token)

        val newProductBasedCollectionVideo = ProductBasedCollectionVideo(token = "pbcv_test")
        assertThatThrownBy {
            updateProductBasedCollection(brandUser, productBasedCollection, newProductBasedCollectionVideo)
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO)

        val brandCollectionVideos2 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        assertThat(brandCollectionVideos2.single().token).isEqualTo(productBasedCollectionVideo.token)
        val retailerVideos2 = getRetailerVideos(retailerUser, productBasedCollection.token!!)
        assertThat(retailerVideos2.single().token).isEqualTo(productBasedCollectionVideo.video!!.token)
    }

    @Test
    @RunJobs
    fun `brand cannot replace video for collection if new video is deleted`() {
        val productBasedCollection = createProductBasedCollectionWithPublishedVideo(brandUser)
        val oldProductBasedCollectionVideo = productBasedCollection.productBasedCollectionVideos.single()

        val brandCollectionVideos = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        assertThat(brandCollectionVideos.single().token).isEqualTo(oldProductBasedCollectionVideo.token)
        val retailerVideos = getRetailerVideos(retailerUser, productBasedCollection.token!!)
        assertThat(retailerVideos.single().token).isEqualTo(oldProductBasedCollectionVideo.video!!.token)

        val newProductBasedCollectionVideo = uploadProductBasedCollectionVideo(brandUser)
        finishProcessingProductBasedCollectionVideo(brandUser, newProductBasedCollectionVideo)
        updateProductBasedCollection(brandUser, productBasedCollection, newProductBasedCollectionVideo)

        assertThatThrownBy {
            updateProductBasedCollection(brandUser, productBasedCollection, oldProductBasedCollectionVideo)
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO)

        val brandCollectionVideos2 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection.token!!)
        assertThat(brandCollectionVideos2.single().token).isEqualTo(newProductBasedCollectionVideo.token)
        val retailerVideos2 = getRetailerVideos(retailerUser, productBasedCollection.token!!)
        assertThat(retailerVideos2.single().token).isEqualTo(newProductBasedCollectionVideo.video!!.token)
    }

    @Test
    @RunJobs
    fun `brand cannot upload video that does not respect size constraints`() {
        assertThatThrownBy {
            brandUser.uploadProductBasedCollectionVideo(fileSizeBytes = null)
        }.isBadRequest("Please provide a file size")

        assertThatThrownBy {
            brandUser.uploadProductBasedCollectionVideo(fileSizeBytes = 2_000_000_001)
        }.isBadRequest("File can't be larger than 2.0 GB")

        settingsMutator.writeSingleValue(VideoSetting.VIDEO_MAX_FILE_SIZE_BYTES, 22_500_000_000)

        assertThatThrownBy {
            brandUser.uploadProductBasedCollectionVideo(fileSizeBytes = 22_500_000_001)
        }.isBadRequest("File can't be larger than 22.5 GB")

        settingsMutator.writeSingleValue(VideoSetting.VIDEO_MAX_FILE_SIZE_BYTES, 999_999_999)

        assertThatThrownBy {
            brandUser.uploadProductBasedCollectionVideo(fileSizeBytes = 1_000_000_000)
        }.isBadRequest("File is too large")

        settingsMutator.writeSingleValue(VideoSetting.VIDEO_MAX_FILE_SIZE_BYTES, 1_000_000_000_000)

        assertThatThrownBy {
            brandUser.uploadProductBasedCollectionVideo(fileSizeBytes = 1_000_000_000_001)
        }.isBadRequest("File is too large")
    }

    @Test
    @RunJobs
    fun `brand cannot create or update collection with more than max amount of videos`() {
        val uploadedProductBasedCollectionVideo1 = uploadProductBasedCollectionVideo(owningUser = brandUser)
        val uploadedProductBasedCollectionVideo2 = uploadProductBasedCollectionVideo(owningUser = brandUser)
        val productBasedCollectionToUpdate = createProductBasedCollectionWithPublishedVideo(brandUser)

        assertThatThrownBy {
            createProductBasedCollection(
                owningUser = brandUser,
                productBasedCollectionVideos = listOf(
                    uploadedProductBasedCollectionVideo1,
                    uploadedProductBasedCollectionVideo2,
                ),
            )
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_MAX_NUMBER_OF_VIDEOS)

        assertThatThrownBy {
            updateProductBasedCollection(
                owningUser = brandUser,
                productBasedCollection = productBasedCollectionToUpdate,
                productBasedCollectionVideos = listOf(
                    uploadedProductBasedCollectionVideo1,
                    uploadedProductBasedCollectionVideo2,
                ),
            )
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_MAX_NUMBER_OF_VIDEOS)
        val brandCollectionVideos = getBrandProductBasedCollectionVideos(brandUser, productBasedCollectionToUpdate.token!!)
        assertThat(brandCollectionVideos.single().token)
            .isEqualTo(productBasedCollectionToUpdate.productBasedCollectionVideos.single().token)
    }

    @Test
    @RunJobs
    fun `brand cannot create or update collection with videos of another brand`() {
        val productBasedCollectionToUpdate = createProductBasedCollection(brandUser)
        val otherBrandProductBasedCollectionVideo = uploadProductBasedCollectionVideo(owningUser = otherBrandUser)

        assertThatThrownBy {
            createProductBasedCollection(
                owningUser = brandUser,
                productBasedCollectionVideo = otherBrandProductBasedCollectionVideo,
            )
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO)

        assertThatThrownBy {
            updateProductBasedCollection(
                owningUser = brandUser,
                productBasedCollection = productBasedCollectionToUpdate,
                productBasedCollectionVideo = otherBrandProductBasedCollectionVideo,
            )
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO)
        val brandCollectionVideos = getBrandProductBasedCollectionVideos(brandUser, productBasedCollectionToUpdate.token!!)
        assertThat(brandCollectionVideos).isEmpty()
    }

    @Test
    @RunJobs
    fun `brand cannot associate video associated with other product based collection even when deleted`() {
        val productBasedCollection1 = createProductBasedCollectionWithPublishedVideo(brandUser)
        val productBasedCollectionVideo1 = productBasedCollection1.productBasedCollectionVideos.single()

        val productBasedCollection2 = createProductBasedCollection(brandUser)

        // An already associated product based collection video is associated with a new product based collection
        assertThatThrownBy {
            updateProductBasedCollection(brandUser, productBasedCollection2, productBasedCollectionVideo1)
        }.isServiceException(
            ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO,
        )

        // Nothing happens when associating to previously associated product based collection video
        val brandCollectionVideos1 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection1.token!!)
        with(brandCollectionVideos1.single()) {
            assertThat(token).isEqualTo(productBasedCollectionVideo1.token)
            assertThat(state).isEqualTo(ProductBasedCollectionVideo.State.PUBLISHED)
        }
        val brandCollectionVideos2 = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection2.token!!)
        assertThat(brandCollectionVideos2).isEmpty()

        // Video for first collection is removed
        updateProductBasedCollection(brandUser, productBasedCollection1, listOf())

        // Exception thrown when trying to associate video with another collection
        assertThatThrownBy {
            updateProductBasedCollection(brandUser, productBasedCollection2, productBasedCollectionVideo1)
        }.isServiceException(
            ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_INVALID_VIDEO,
        )
        val brandCollectionVideos1Final = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection1.token!!)
        assertThat(brandCollectionVideos1Final).isEmpty()
        val brandCollectionVideos2Final = getBrandProductBasedCollectionVideos(brandUser, productBasedCollection2.token!!)
        assertThat(brandCollectionVideos2Final).isEmpty()
    }

    @Test
    @RunJobs
    fun `Forbidden thrown when not brand user tries to access video upload API`() {
        assertThatThrownBy {
            retailerUser.uploadProductBasedCollectionVideo()
        }.isForbidden()

        assertThatThrownBy {
            loggedOutUser.uploadProductBasedCollectionVideo()
        }.isForbidden()
    }

    private fun createProductBasedCollection(
        owningUser: BrandUserTester,
        state: ProductBasedCollectionState = ProductBasedCollectionState.PUBLISHED,
        productBasedCollectionVideo: ProductBasedCollectionVideo,
    ): ProductBasedCollection {
        return createProductBasedCollection(owningUser, state, listOf(productBasedCollectionVideo))
    }

    private fun createProductBasedCollection(
        owningUser: BrandUserTester,
        state: ProductBasedCollectionState = ProductBasedCollectionState.PUBLISHED,
        productBasedCollectionVideos: List<ProductBasedCollectionVideo> = listOf(),
    ): ProductBasedCollection {
        val productEvent = serviceEventFixture.createProduct(productEventTemplate)
        serviceEventFixture.createProductOption(productEvent, productOptionEventTemplate)

        val product = owningUser.getProduct(productEvent.token.id)
        return owningUser.createProductBasedCollection(
            productBasedCollectionTestUtils.createProductBasedCollectionProto(
                products = listOf(product),
                state = state,
                brandToken = owningUser.brandToken,
                thumbnailImage = selectProductImage(product)!!,
                productBasedCollectionVideos = productBasedCollectionVideos,
            ),
        )
    }

    private fun uploadProductBasedCollectionVideo(owningUser: AbstractUserTester): ProductBasedCollectionVideo {
        return owningUser.uploadProductBasedCollectionVideo().productBasedCollectionVideo!!
    }

    private fun getBrandProductBasedCollectionVideos(
        owningUser: AbstractUserTester,
        token: String?,
    ): List<ProductBasedCollectionVideo> {
        return owningUser
            .getBrandProductBasedCollection(token!!.toToken())
            .productCollection!!
            .productBasedCollectionVideos
    }

    private fun getRetailerVideos(requestUser: AbstractUserTester, token: String?): List<Video> {
        return requestUser.getRetailerProductBasedCollection(token!!.toToken()).productCollection!!.videos
    }

    private fun createProductBasedCollectionWithPublishedVideo(
        owningUser: BrandUserTester,
    ): ProductBasedCollection {
        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(owningUser)
        val productBasedCollection = createProductBasedCollection(
            owningUser = owningUser,
            productBasedCollectionVideo = productBasedCollectionVideo,
        )
        finishProcessingProductBasedCollectionVideo(owningUser, productBasedCollectionVideo)
        assertThat(productBasedCollection.productBasedCollectionVideos.map { it.token })
            .isEqualTo(listOf(productBasedCollectionVideo.token))
        return productBasedCollection
    }

    private fun updateProductBasedCollectionWithNewPublishedVideo(
        owningUser: BrandUserTester,
        productBasedCollection: ProductBasedCollection,
    ): ProductBasedCollectionVideo {
        val productBasedCollectionVideo = uploadProductBasedCollectionVideo(owningUser)
        finishProcessingProductBasedCollectionVideo(owningUser, productBasedCollectionVideo)
        val updatedCollection = updateProductBasedCollection(
            owningUser,
            productBasedCollection,
            productBasedCollectionVideo,
        )
        assertThat(updatedCollection.productBasedCollectionVideos.map { it.token })
            .isEqualTo(listOf(productBasedCollectionVideo.token))
        return productBasedCollectionVideo
    }

    private fun updateProductBasedCollection(
        owningUser: AbstractUserTester,
        productBasedCollection: ProductBasedCollection,
        productBasedCollectionVideo: ProductBasedCollectionVideo,
        state: ProductBasedCollectionState? = null,
    ): ProductBasedCollection {
        return updateProductBasedCollection(
            owningUser = owningUser,
            productBasedCollection = productBasedCollection,
            productBasedCollectionVideos = listOf(productBasedCollectionVideo),
            state = state,
        )
    }

    private fun updateProductBasedCollection(
        owningUser: AbstractUserTester,
        productBasedCollection: ProductBasedCollection,
        productBasedCollectionVideos: List<ProductBasedCollectionVideo>,
        state: ProductBasedCollectionState? = null,
    ): ProductBasedCollection {
        val stateToSave = state ?: productBasedCollection.state
        val updatedProductBasedCollection = productBasedCollection.copy(
            productBasedCollectionVideos = productBasedCollectionVideos,
            state = stateToSave,
        )
        val updatedCollection = owningUser.updateProductBasedCollection(updatedProductBasedCollection)
        assertThat(updatedCollection.productBasedCollectionVideos.map { it.token })
            .isEqualTo(productBasedCollectionVideos.map { it.token })
        return updatedCollection
    }

    private fun finishProcessingProductBasedCollectionVideo(
        owningUser: BrandUserTester,
        productBasedCollectionVideo: ProductBasedCollectionVideo,
    ) {
        val videoLifecycleManager = videoLifecycleManagerFactory.create(owningUser)
        videoLifecycleManager.advanceThroughToState(
            productBasedCollectionVideo.video!!.token!!,
            Video.State.PROCESSED,
        )
    }
}
