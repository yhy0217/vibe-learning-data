package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113
import com.faire.pdp.PdpSetting.PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID
import com.faire.proto.video.ProductVideo
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val IMPORT_BATCH_ID = "shopify-oneshot-2026q1"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class StagedProductVideoExperimentTest {
    private val settings = mockk<Settings>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val experiment = StagedProductVideoExperiment(settings, actionScopedRequestInformation)

    private val retailerSessionData = FakeRetailerSessionData(Token.generate<RETAILER>())
    private val stagedVideo = ProductVideo(token = "pv_staged", state = ProductVideo.State.STAGED)

    private val hasStagedBatches = mutableListOf<String>()
    private val loadedBatches = mutableListOf<String>()
    private var productHasStagedVideos = true

    @BeforeEach
    fun setUp() {
        every { settings.get(PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID) } returns IMPORT_BATCH_ID
    }

    @Test
    fun `treatment retailer gets the staged videos with their stored state and is exposed`() {
        stubAssignment(isTreatment = true)

        val videos = stagedVideosToShow()

        assertThat(videos).containsExactly(stagedVideo)
        assertThat(videos.map { it.state }).containsExactly(ProductVideo.State.STAGED)
        assertThat(hasStagedBatches).containsExactly(IMPORT_BATCH_ID)
        assertThat(loadedBatches).containsExactly(IMPORT_BATCH_ID)
        verifyAssignmentRecorded(times = 1)
    }

    @Test
    fun `control retailer gets nothing and skips the staged load but is exposed`() {
        stubAssignment(isTreatment = false)

        val videos = stagedVideosToShow()

        assertThat(videos).isEmpty()
        assertThat(hasStagedBatches).containsExactly(IMPORT_BATCH_ID)
        assertThat(loadedBatches).isEmpty()
        verifyAssignmentRecorded(times = 1)
    }

    @Test
    fun `treatment retailer is not exposed when the product has no staged videos`() {
        stubAssignment(isTreatment = true)
        productHasStagedVideos = false

        val videos = stagedVideosToShow()

        assertThat(videos).isEmpty()
        assertThat(loadedBatches).isEmpty()
        verifyAssignmentRecorded(times = 0)
    }

    @Test
    fun `control retailer is not exposed when the product has no staged videos`() {
        stubAssignment(isTreatment = false)
        productHasStagedVideos = false

        val videos = stagedVideosToShow()

        assertThat(videos).isEmpty()
        assertThat(loadedBatches).isEmpty()
        verifyAssignmentRecorded(times = 0)
    }

    @Test
    fun `dark read treatment retailer gets the staged videos without being exposed`() {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk<RequestInformation> {
            every { isPerfDarkReads } returns true
        }
        every { settings.get(retailerSessionData, PDP_STAGED_PRODUCT_VIDEO_XP_261113) } returns true

        val videos = stagedVideosToShow()

        assertThat(videos).containsExactly(stagedVideo)
        assertThat(loadedBatches).containsExactly(IMPORT_BATCH_ID)
        verifyAssignmentRecorded(times = 0)
    }

    @Test
    fun `blank import batch id reads nothing and records no assignment`() {
        every { settings.get(PDP_STAGED_PRODUCT_VIDEO_XP_261113_IMPORT_BATCH_ID) } returns ""

        val videos = stagedVideosToShow()

        assertThat(videos).isEmpty()
        assertThat(hasStagedBatches).isEmpty()
        assertThat(loadedBatches).isEmpty()
        verifyAssignmentRecorded(times = 0)
    }

    private fun stagedVideosToShow(): List<ProductVideo> {
        return experiment.stagedVideosToShow(
            retailerSessionData = retailerSessionData,
            hasStagedVideos = { importBatchId ->
                hasStagedBatches += importBatchId
                productHasStagedVideos
            },
            loadStagedVideos = { importBatchId ->
                loadedBatches += importBatchId
                listOf(stagedVideo)
            },
        )
    }

    private fun stubAssignment(isTreatment: Boolean) {
        every {
            settings.getAndRecordAssignment(retailerSessionData, PDP_STAGED_PRODUCT_VIDEO_XP_261113)
        } returns isTreatment
    }

    private fun verifyAssignmentRecorded(times: Int) {
        verify(exactly = times) {
            settings.getAndRecordAssignment(any<FakeRetailerSessionData>(), PDP_STAGED_PRODUCT_VIDEO_XP_261113)
        }
    }
}
