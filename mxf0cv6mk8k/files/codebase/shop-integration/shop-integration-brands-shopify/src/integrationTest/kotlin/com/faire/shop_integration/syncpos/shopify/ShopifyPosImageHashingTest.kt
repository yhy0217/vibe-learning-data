package com.faire.shop_integration.syncpos.shopify

import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.FakeImageDownloader
import com.faire.images.ForbiddenImageException
import com.faire.images.NotFoundImageException
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.image_hashing.ComputePosImageV2HashJob
import com.faire.shop_integration.syncpos.image_hashing.ComputePosImageV2HashJobHandler
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.image_hashing.PosImageHashingTestHelper
import com.faire.test.shop_integration.image_hashing.PosImageHashingTestHelper.Companion.HASH_OF_IMAGE_BYTES
import com.faire.test.shop_integration.image_hashing.PosImageHashingTestHelper.Companion.IMAGE_BYTES
import com.faire.test.shop_integration.image_hashing.PosImageHashingTestHelper.Companion.IMAGE_URL
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.enums.MediaStatus
import com.squareup.wire.toHttpUrl
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.AbstractStringAssert
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OTHER_IMAGE_URL = "https://www.shopify.com/images/2"
private val OTHER_IMAGE_BYTES = ByteArray(10)
private const val HASH_OF_OTHER_IMAGE_BYTES = "01d448afd928065458cf670b60f5a594d735af0172c8d67f22a81680132681ca"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyPosImageHashingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var computePosImageV2HashJobHandler: ComputePosImageV2HashJobHandler

    @Inject
    private lateinit var imageDownloader: FakeImageDownloader

    @Inject
    lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var posImageHashingTestHelper: PosImageHashingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `should set image hash when a POS image is created`() {
        posImageHashingTestHelper.createShopifyProductWithDefaultReadyImage(brandsPosTester)
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }
    }

    @Test
    fun `should set image hash when a POS image is updated`() {
        val shopifyProductId = posImageHashingTestHelper.createShopifyProduct(
            brandsPosTester = brandsPosTester,
            imageUrl = OTHER_IMAGE_URL,
            imageBytes = OTHER_IMAGE_BYTES,
        )
        assertImageHash { it.isEqualTo(HASH_OF_OTHER_IMAGE_BYTES) }

        posImageHashingTestHelper.updateShopifyProductImage(brandsPosTester, shopifyProductId, IMAGE_URL, IMAGE_BYTES)
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }
    }

    @Test
    fun `should skip image hashing job if the URL has since been updated`() {
        posImageHashingTestHelper.createShopifyProductWithDefaultReadyImage(brandsPosTester)
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }

        val dbPosImageV2Id = transactor.callPrimaryReadOnly { session ->
            getDbPosImageV2(session).id
        }

        // Simulate a job being published with an old URL
        val jobRun = computePosImageV2HashJobHandler.handle(
            ComputePosImageV2HashJob(
                brandToken = brandsPosTester.brandToken,
                posImageId = dbPosImageV2Id,
                imageUrl = OTHER_IMAGE_URL,
            ),
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("URL has been modified since job was published")
        }
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }
    }

    @Test
    fun `should skip image hashing job if the image is not found`() {
        posImageHashingTestHelper.createShopifyProductWithDefaultReadyImage(brandsPosTester)

        val (posImageV2Id, imageUrl) = transactor.callPrimaryReadOnly { session ->
            val dbImage = getDbPosImageV2(session)
            Pair(dbImage.id, dbImage.externalUrl!!)
        }

        imageDownloader.throwExceptions[imageUrl.toHttpUrl()] = NotFoundImageException()

        val jobRun = computePosImageV2HashJobHandler.handle(
            ComputePosImageV2HashJob(
                brandToken = brandsPosTester.brandToken,
                posImageId = posImageV2Id,
                imageUrl = imageUrl,
            ),
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Image not found at $imageUrl")
        }
    }

    @Test
    fun `should skip image hashing job if the image is forbidden`() {
        posImageHashingTestHelper.createShopifyProductWithDefaultReadyImage(brandsPosTester)

        val (posImageV2Id, imageUrl) = transactor.callPrimaryReadOnly { session ->
            val dbImage = getDbPosImageV2(session)
            Pair(dbImage.id, dbImage.externalUrl!!)
        }

        imageDownloader.throwExceptions[imageUrl.toHttpUrl()] = ForbiddenImageException()

        val jobRun = computePosImageV2HashJobHandler.handle(
            ComputePosImageV2HashJob(
                brandToken = brandsPosTester.brandToken,
                posImageId = posImageV2Id,
                imageUrl = imageUrl,
            ),
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Image forbidden at $imageUrl")
        }
    }

    @Test
    fun `should retry image hashing job if the image cannot be downloaded`() {
        posImageHashingTestHelper.createShopifyProductWithDefaultReadyImage(brandsPosTester)
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }

        imageDownloader.imageBytes[OTHER_IMAGE_URL.toHttpUrl()] = null
        val dbPosImageV2Id = transactor.callPrimary { session ->
            val dbPosImageV2 = getDbPosImageV2(session)
            dbPosImageV2.updateExternalUrl(OTHER_IMAGE_URL)
            dbPosImageV2.id
        }

        // Simulate a job being published with a URL that cannot be downloaded
        val jobRun = computePosImageV2HashJobHandler.handle(
            ComputePosImageV2HashJob(
                brandToken = brandsPosTester.brandToken,
                posImageId = dbPosImageV2Id,
                imageUrl = OTHER_IMAGE_URL,
            ),
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.RETRY)
            assertThat(message).isEqualTo("Could not download image from $OTHER_IMAGE_URL")
        }
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }
    }

    @Test
    fun `should skip image hashing job if there is no URL associated with the image`() {
        posImageHashingTestHelper.createShopifyProductWithDefaultReadyImage(brandsPosTester)
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }

        val dbPosImageV2Id = transactor.callPrimary { session ->
            val dbPosImageV2 = getDbPosImageV2(session)
            dbPosImageV2.updateExternalUrl(null)
            dbPosImageV2.id
        }

        // Simulate a job being published with a valid URL, but the underlying DbPosImageEntity has no URL
        val jobRun = computePosImageV2HashJobHandler.handle(
            ComputePosImageV2HashJob(
                brandToken = brandsPosTester.brandToken,
                posImageId = dbPosImageV2Id,
                imageUrl = OTHER_IMAGE_URL,
            ),
        )

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("No URL found for image")
        }
        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }
    }

    @Test
    fun `should skip image hashing job if an image is created without URL`() {
        posImageHashingTestHelper.createShopifyProduct(
            brandsPosTester = brandsPosTester,
            imageUrl = null,
            imageBytes = null,
            mediaStatus = MediaStatus.UPLOADED,
        )

        assertImageHash { it.isNull() }

        assertThat(jobPublisher.publishedJobsCount<ComputePosImageV2HashJob>()).isEqualTo(0)
    }

    @Test
    fun `when a media image gets ready, it triggers image hashing`() {
        val shopifyProductId = posImageHashingTestHelper.createShopifyProduct(
            brandsPosTester = brandsPosTester,
            imageUrl = null,
            imageBytes = null,
            mediaStatus = MediaStatus.UPLOADED,
        )

        jobPublisher.clearJobs<ComputePosImageV2HashJob>()
        posImageHashingTestHelper.updateShopifyProductImage(
            brandsPosTester = brandsPosTester,
            shopifyProductId = shopifyProductId,
            imageUrl = IMAGE_URL,
            imageBytes = IMAGE_BYTES,
            mediaStatus = MediaStatus.READY,
        )

        assertImageHash { it.isEqualTo(HASH_OF_IMAGE_BYTES) }
        assertThat(jobPublisher.publishedJobsCount<ComputePosImageV2HashJob>()).isNotEqualTo(0)
    }

    private fun getDbPosImageV2(session: ReadSession): DbPosImageV2 {
        return session.withoutIndexChecking {
            session.createYawnCriteria(DbPosProductTable).uniqueResult()!!.imagesV2.single()
        }
    }

    private fun assertImageHash(block: (AbstractStringAssert<*>) -> Unit) {
        transactor.callPrimary { session -> block(assertThat(getDbPosImageV2(session).imageHash)) }
    }
}
