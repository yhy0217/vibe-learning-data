package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.product_tiles.ProductTileSetting.RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.search.client.utils.RequestContainerNames.DISCOVER_PAGE_CONTAINER_NAME
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT = 3
private const val QUERY = "candle"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutSearchPageRenderableProductTilesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @BeforeEach
    fun setUp() {
        settingAssignmentRecorder.reset()
        val brand = testSetupHelper.createBrand()
        val products = List(PRODUCT_COUNT) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = QUERY,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )
    }

    @Test
    fun `logged-out visitor in treatment gets renderable tiles alongside legacy tiles and is recorded`() {
        writeExperimentConfiguration()

        val response = fetchSearchProductTiles(includeRenderableProductTiles = true)

        with(response) {
            assertThat(productTiles).hasSize(PRODUCT_COUNT)
            assertThat(renderableProductTiles.map { it.metadata!!.productToken })
                .containsExactlyElementsOf(productTiles.map { it.product!!.token })
            assertThat(productTiles.map { it.product!!.impressionId }).doesNotContainNull()
            assertThat(renderableProductTiles.map { it.metadata!!.loggingMetadata!!.impressionId })
                .containsExactlyElementsOf(productTiles.map { it.product!!.impressionId })
            assertThat(renderableProductTiles.map { it.brandInfo?.brandToken })
                .containsExactlyElementsOf(productTiles.map { it.product!!.brandToken })
        }
        settingAssignmentRecorder.assertAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    @Test
    fun `logged-out visitor in control gets only legacy tiles`() {
        settingsMutator.writeSingleValue(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201, false)

        val response = fetchSearchProductTiles(includeRenderableProductTiles = true)

        assertLegacyOnly(response)
    }

    @Test
    fun `callers that do not ask for renderable tiles get only legacy tiles and are not assigned`() {
        writeExperimentConfiguration()

        val response = fetchSearchProductTiles(includeRenderableProductTiles = null)

        assertLegacyOnly(response)
        settingAssignmentRecorder.assertNoAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    private fun fetchSearchProductTiles(includeRenderableProductTiles: Boolean?): GetSearchPageProductTilesResponse {
        return anonymousUserTesterFactory.create().apiLoggedOutFetchSearchPageProductTiles(
            GetSearchPageProductTilesRequest(
                query = QUERY,
                containerName = DISCOVER_PAGE_CONTAINER_NAME,
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = PRODUCT_COUNT.toLong()),
                includeRenderableProductTiles = includeRenderableProductTiles,
            ),
        )
    }

    private fun writeExperimentConfiguration() {
        settingsMutator.writeConfiguration(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control(name = "control") {
                    value = false
                    ratio = percent(0)
                }
                treatment(name = "treatment") {
                    value = true
                    ratio = percent(100)
                }
            }
        }
    }

    private fun assertLegacyOnly(response: GetSearchPageProductTilesResponse) {
        with(response) {
            assertThat(productTiles).hasSize(PRODUCT_COUNT)
            assertThat(renderableProductTiles).isEmpty()
        }
    }
}
