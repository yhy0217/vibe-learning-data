package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.rendering.RenderableProductTileCandidatesProducer
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.TitleSuggestion
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import com.faire.product_listing_quality.suggestion.RecordingAppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.SuggestionCandidate
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_CONTAINER = "FirstRecommender"
private const val SECOND_CONTAINER = "SecondRecommender"
private const val IMPRESSION_ID = "imp_1"
private const val SECOND_IMPRESSION_ID = "imp_2"
private const val REQUEST_ID = "request-id"
private const val ORIGINAL_NAME = "Original name"
private const val SUGGESTED_TITLE = "Suggested title"

private val SURFACE = Surface.PRODUCT_BASED_COLLECTION
private val ENABLED_TITLE_MODEL_VERSIONS = listOf(TitleRecommendation.ModelVersion.V1)

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ContainerProductNamesProducerTest {
    private val productExperimentation = mockk<ListingQualityProductExperimentation>()
    private val recorder = RecordingAppliedSuggestionRecorder()
    private val producer = ContainerProductNamesProducer(productExperimentation, recorder)
    private val candidatesProducer = RenderableProductTileCandidatesProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()
    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `maps each product to its enabled suggested title, or its existing name without a suggestion`() {
        givenExperiment(enabledTitleModelVersions = ENABLED_TITLE_MODEL_VERSIONS)

        val result = produces(
            containers = listOf(
                container(
                    FIRST_CONTAINER,
                    listOf(tile(productToken, IMPRESSION_ID), tile(otherProductToken, IMPRESSION_ID)),
                ),
                container(SECOND_CONTAINER, listOf(tile(productToken, SECOND_IMPRESSION_ID))),
            ),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
        )

        assertThat(result).isEqualTo(
            mapOf(
                ContainerKey(FIRST_CONTAINER) to mapOf(
                    productToken to SUGGESTED_TITLE,
                    otherProductToken to ORIGINAL_NAME,
                ),
                ContainerKey(SECOND_CONTAINER) to mapOf(productToken to SUGGESTED_TITLE),
            ),
        )
    }

    @Test
    fun `keeps the existing name when the title model version is not enabled`() {
        givenExperiment(enabledTitleModelVersions = listOf(TitleRecommendation.ModelVersion.V2))

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken, IMPRESSION_ID)))),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
        )

        assertThat(result).isEqualTo(mapOf(ContainerKey(FIRST_CONTAINER) to mapOf(productToken to ORIGINAL_NAME)))
    }

    @Test
    fun `records each treatment tile's title decision with the surface, request id and impression id`() {
        givenExperiment(enabledTitleModelVersions = ENABLED_TITLE_MODEL_VERSIONS)

        produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken, IMPRESSION_ID)))),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        with(recorder.calls.single()) {
            assertThat(productToken).isEqualTo(this@ContainerProductNamesProducerTest.productToken)
            assertThat(surface).isEqualTo(SURFACE)
            assertThat(requestId).isEqualTo(REQUEST_ID)
            assertThat(impressionId).isEqualTo(IMPRESSION_ID)
            assertThat(candidates.map { it.type to it.reason }).containsExactly(
                SuggestionCandidate.Type.TITLE to SuggestionCandidate.Reason.APPLIED,
            )
        }
    }

    @Test
    fun `names and records only tiles within the container limit`() {
        givenExperiment(enabledTitleModelVersions = ENABLED_TITLE_MODEL_VERSIONS)

        val container = container(
            FIRST_CONTAINER,
            listOf(tile(productToken, IMPRESSION_ID), tile(otherProductToken, SECOND_IMPRESSION_ID)),
            maxTilesToShow = 1,
        )
        val result = produces(
            containers = listOf(container),
            suggestions = listOf(productToken, otherProductToken).associateWith { titleSuggestion(it) },
            surface = SURFACE,
        )

        assertThat(result.getValue(container.containerKey)).containsOnlyKeys(productToken)
        assertThat(recorder.calls.map { it.impressionId }).containsExactly(IMPRESSION_ID)
    }

    @Test
    fun `records control tiles but keeps their existing names when the retailer has no enabled experiments`() {
        givenExperiment(enabledTitleModelVersions = listOf())

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken, IMPRESSION_ID)))),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(mapOf(productToken to ORIGINAL_NAME))
        assertThat(recorder.calls.single().candidates.map { it.type to it.reason }).containsExactly(
            SuggestionCandidate.Type.TITLE to SuggestionCandidate.Reason.CONTROL,
        )
    }

    @Test
    fun `does not record without a surface or when applied suggestion recording is off`() {
        givenExperiment(enabledTitleModelVersions = ENABLED_TITLE_MODEL_VERSIONS)
        val containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken, IMPRESSION_ID))))
        val suggestions = mapOf(productToken to titleSuggestion(productToken))

        produces(containers = containers, suggestions = suggestions)
        givenExperiment(enabledTitleModelVersions = ENABLED_TITLE_MODEL_VERSIONS, useAppliedSuggestionRecording = false)
        val result = produces(
            containers = containers,
            suggestions = suggestions,
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEqualTo(mapOf(productToken to SUGGESTED_TITLE))
        assertThat(recorder.calls).isEmpty()
    }

    @Test
    fun `keeps existing names and records nothing without an experimentation status`() {
        every { productExperimentation.getAllExperiments() } returns null

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken, IMPRESSION_ID)))),
            suggestions = mapOf(productToken to titleSuggestion(productToken)),
            surface = SURFACE,
            requestId = REQUEST_ID,
        )

        assertThat(result).isEqualTo(mapOf(ContainerKey(FIRST_CONTAINER) to mapOf(productToken to ORIGINAL_NAME)))
        assertThat(recorder.calls).isEmpty()
    }

    private fun produces(
        containers: List<ProductTileContainerData>,
        suggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        surface: Surface? = null,
        requestId: String? = null,
    ): Map<ContainerKey, Map<Token<PRODUCT>, String>> {
        return producer.produces(
            tiles = candidatesProducer.produces(containers.associateBy { it.containerKey }),
            productContentSuggestions = suggestions,
            surface = surface,
            requestId = requestId,
        )
    }

    private fun givenExperiment(
        enabledTitleModelVersions: List<TitleRecommendation.ModelVersion>,
        useAppliedSuggestionRecording: Boolean = true,
    ) {
        every { productExperimentation.getAllExperiments() } returns ExperimentationStatus(
            retailerToken = retailerToken,
            enabledHisModelVersions = listOf(),
            enabledFocusModelVersions = listOf(),
            enabledTitleModelVersions = enabledTitleModelVersions,
            useAppliedSuggestionRecording = useAppliedSuggestionRecording,
        )
    }

    private fun titleSuggestion(productToken: Token<PRODUCT>): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            title = TitleSuggestion(byModelVersion = mapOf(TitleRecommendation.ModelVersion.V1 to SUGGESTED_TITLE)),
        )
    }

    private fun container(
        name: String,
        tiles: List<ProductTileData>,
        maxTilesToShow: Int? = null,
    ): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = ContainerKey(name),
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy(), maxTilesToShow = maxTilesToShow),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = tiles,
        )
    }

    private fun tile(productToken: Token<PRODUCT>, impressionId: String): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(
                token = productToken.id,
                name = ORIGINAL_NAME,
                impressionId = impressionId,
            ),
        )
    }
}
