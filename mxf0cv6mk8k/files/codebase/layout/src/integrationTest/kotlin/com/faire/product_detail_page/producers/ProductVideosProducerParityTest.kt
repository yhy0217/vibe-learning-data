package com.faire.product_detail_page.producers

import com.faire.catalogs.videos.ProductVideoEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID
import com.faire.proto.video.ProductVideo
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.random.Random

private const val IMPORT_BATCH_ID = "shopify-oneshot-2026q1"
private const val OTHER_IMPORT_BATCH_ID = "shopify-oneshot-2025q4"
private const val PUBLISHED = "PUBLISHED"
private const val STAGED = "STAGED"
private val SEED_START = DateTime.parse("2026-11-01T00:00:00Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductVideosProducerParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var productVideosProducer: ProductVideosProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val retailerSessionData = FakeRetailerSessionData(Token.generate<RETAILER>())

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken).token
        settingsMutator.writeSingleValue(PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID, IMPORT_BATCH_ID)
        assignAllRetailersTo(isTreatment = true)
    }

    @Test
    fun `treatment retailer gets the published videos then the batch's staged videos latest first and is exposed`() {
        val seeded = seedPublishedAndBatch()

        val videos = productVideosProducer.produces(productToken, retailerSessionData)

        assertThat(videos.map { it.token }).containsExactly(seeded.published, seeded.newerStaged, seeded.olderStaged)
        assertThat(videos.map { it.state })
            .containsExactly(ProductVideo.State.PUBLISHED, ProductVideo.State.STAGED, ProductVideo.State.STAGED)
        settingAssignmentRecorder.assertBucketed(
            PDP_STAGED_PRODUCT_VIDEO_XP_261113,
            retailerSessionData.retailerToken.id,
            settingValue = true,
        )
    }

    @Test
    fun `dark read treatment retailer gets the same videos as the real read without being exposed`() {
        val seeded = seedPublishedAndBatch()

        val videos = actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(RequestInformation.PERF_DARK_READ_HEADER to "true"),
            enterActionScope = true,
        ) {
            productVideosProducer.produces(productToken, retailerSessionData)
        }

        assertThat(videos.map { it.token }).containsExactly(seeded.published, seeded.newerStaged, seeded.olderStaged)
        settingAssignmentRecorder.assertNoAssignments(PDP_STAGED_PRODUCT_VIDEO_XP_261113)
    }

    @Test
    fun `control retailer gets only the published videos and is exposed`() {
        assignAllRetailersTo(isTreatment = false)
        val seeded = seedPublishedAndBatch()

        val videos = productVideosProducer.produces(productToken, retailerSessionData)

        assertThat(videos.map { it.token }).containsExactly(seeded.published)
        settingAssignmentRecorder.assertBucketed(
            PDP_STAGED_PRODUCT_VIDEO_XP_261113,
            retailerSessionData.retailerToken.id,
            settingValue = false,
        )
    }

    @Test
    fun `without an import batch id the retailer gets only the published videos and is not exposed`() {
        settingsMutator.writeSingleValue(PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID, "")
        val seeded = seedPublishedAndBatch()

        val videos = productVideosProducer.produces(productToken, retailerSessionData)

        assertThat(videos.map { it.token }).containsExactly(seeded.published)
        settingAssignmentRecorder.assertNoAssignments(PDP_STAGED_PRODUCT_VIDEO_XP_261113)
    }

    @Test
    fun `without staged videos in the batch the retailer gets only the published videos and is not exposed`() {
        val published = seedVideo(PUBLISHED, minutesAfterStart = 1)
        seedVideo(STAGED, minutesAfterStart = 2, importBatchId = OTHER_IMPORT_BATCH_ID)
        seedVideo(STAGED, minutesAfterStart = 3, importBatchId = IMPORT_BATCH_ID, isDeleted = true)

        val videos = productVideosProducer.produces(productToken, retailerSessionData)

        assertThat(videos.map { it.token }).containsExactly(published)
        settingAssignmentRecorder.assertNoAssignments(PDP_STAGED_PRODUCT_VIDEO_XP_261113)
    }

    @Test
    fun `with a full page of published videos the retailer gets only those and is not exposed`() {
        val published = List(20) { seedVideo(PUBLISHED, minutesAfterStart = it) }
        seedVideo(STAGED, minutesAfterStart = 30, importBatchId = IMPORT_BATCH_ID)

        val videos = productVideosProducer.produces(productToken, retailerSessionData)

        assertThat(videos.map { it.token }).containsExactlyElementsOf(published.reversed())
        settingAssignmentRecorder.assertNoAssignments(PDP_STAGED_PRODUCT_VIDEO_XP_261113)
    }

    @Test
    fun `treatment retailer gets the staged videos that fit in the page after the published ones`() {
        val published = List(15) { seedVideo(PUBLISHED, minutesAfterStart = it) }
        val staged = List(10) { seedVideo(STAGED, minutesAfterStart = 30 + it, importBatchId = IMPORT_BATCH_ID) }

        val videos = productVideosProducer.produces(productToken, retailerSessionData)

        assertThat(videos.map { it.token })
            .containsExactlyElementsOf(published.reversed() + staged.reversed().take(5))
    }

    @Test
    fun `logged out session gets no videos and is not exposed`() {
        seedPublishedAndBatch()

        val videos = productVideosProducer.produces(productToken, FakeLoggedOutSessionData)

        assertThat(videos).isEmpty()
        settingAssignmentRecorder.assertNoAssignments(PDP_STAGED_PRODUCT_VIDEO_XP_261113)
    }

    @Test
    fun `brand session gets only the published videos and is not exposed`() {
        val seeded = seedPublishedAndBatch()

        val videos = productVideosProducer.produces(productToken, FakeBrandSessionData(brandToken))

        assertThat(videos.map { it.token }).containsExactly(seeded.published)
        settingAssignmentRecorder.assertNoAssignments(PDP_STAGED_PRODUCT_VIDEO_XP_261113)
    }

    private fun assignAllRetailersTo(isTreatment: Boolean) {
        settingsMutator.writeConfiguration(PDP_STAGED_PRODUCT_VIDEO_XP_261113) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control("control") {
                    ratio = if (isTreatment) ZERO_PERCENT else ONE_HUNDRED_PERCENT
                    value = false
                }
                treatment("treatment") {
                    ratio = if (isTreatment) ONE_HUNDRED_PERCENT else ZERO_PERCENT
                    value = true
                }
            }
        }
        settingAssignmentRecorder.reset()
    }

    private fun seedPublishedAndBatch(): SeededVideos {
        val published = seedVideo(PUBLISHED, minutesAfterStart = 1)
        val olderStaged = seedVideo(STAGED, minutesAfterStart = 2, importBatchId = IMPORT_BATCH_ID)
        val newerStaged = seedVideo(STAGED, minutesAfterStart = 3, importBatchId = IMPORT_BATCH_ID)
        seedVideo(STAGED, minutesAfterStart = 4, importBatchId = OTHER_IMPORT_BATCH_ID)
        seedVideo(STAGED, minutesAfterStart = 5, importBatchId = IMPORT_BATCH_ID, isDeleted = true)
        return SeededVideos(published = published, olderStaged = olderStaged, newerStaged = newerStaged)
    }

    private fun seedVideo(
        state: String,
        minutesAfterStart: Int,
        importBatchId: String? = null,
        isDeleted: Boolean = false,
    ): String {
        val token = Token.generate<PRODUCT_VIDEO>()
        val updatedAt = SEED_START.plusMinutes(minutesAfterStart)
        eventBus.simulatePublish(
            ProductVideoEvent(
                token = token,
                version = 1L,
                videoId = Random.nextLong(1, Long.MAX_VALUE),
                productToken = productToken,
                brandToken = brandToken,
                state = state,
                isDeleted = isDeleted,
                createdAt = updatedAt,
                updatedAt = updatedAt,
                importBatchId = importBatchId,
            ),
        )
        return token.id
    }

    private data class SeededVideos(
        val published: String,
        val olderStaged: String,
        val newerStaged: String,
    )
}
