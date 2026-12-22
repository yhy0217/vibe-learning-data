package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.QueryParameters
import com.faire.core.session.RequestInformation
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentPlatform
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerAsyncExecutor
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithPlatform
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataProducerComponentTest {

    private val asyncExecutor: LayoutCompilerAsyncExecutor = mockk()

    private val producer = RecommenderDataProducer(
        layoutCompilerAsyncExecutor = asyncExecutor,
    )

    @Test
    fun `writes component recommender data when identifier based recommenders are present`() {
        val identifier = "test_identifier"

        val layoutCalculator = mockk<LayoutCalculator>(relaxed = true)
        val context = TestLayoutCompilerContext(layoutCalculator = layoutCalculator)
            .setIdentifier(identifier)

        val layoutCalculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)

        val fetchedRecommenderData =
            FetchedRecommenderDataFromDbProducer.FetchedRecommenderData(recommenderData = listOf(), needRegeneration = false)

        val calculatedRecommenderData: List<RecommenderData> = listOf(
            SimpleRecommenderData(
                identifier = identifier,
                recommenderClassName = "RecommenderA",
                onClickEventName = null,
                type = ComponentType.BUTTON,
            ),
            SimpleRecommenderData(
                identifier = identifier,
                recommenderClassName = "RecommenderA",
                onClickEventName = null,
                type = ComponentType.BUTTON,
            ),
        )

        val identifierBasedRecommenders:
            List<IdentifierBasedComponentRecommender<RecommenderData, RecommenderData>> =
            listOf(mockk(relaxed = true))

        every { asyncExecutor.execute(any()) } answers {
            firstArg<() -> Unit>().invoke()
        }

        var storedComponentData: Map<String, List<RecommenderData>>? = null

        every {
            layoutCalculator.storeComponentDataToDb<RecommenderData>(
                identifier = identifier,
                componentData = any(),
                partialRefresh = any(),
            )
        } answers {
            storedComponentData = secondArg() as Map<String, List<RecommenderData>>
        }

        val result = producer.produces(
            context = context,
            layoutCalculatorContext = layoutCalculatorContext,
            fetchedRecommenderData = fetchedRecommenderData,
            calculatedRecommenderData = calculatedRecommenderData,
            identifierBasedRecommenders = identifierBasedRecommenders,
        )

        // Fetched is empty here, so the result is just the calculated data.
        assertThat(result).isEqualTo(calculatedRecommenderData)

        // Component data should be grouped by recommenderClassName.
        assertThat(storedComponentData).isEqualTo(
            mapOf(
                "RecommenderA" to calculatedRecommenderData,
            ),
        )
    }

    @Test
    fun `filters platform specific recommender data based on context platform`() {
        val identifier = "platform_test_identifier"

        val layoutCalculator = mockk<LayoutCalculator>(relaxed = true)
        val context = TestLayoutCompilerContext(layoutCalculator = layoutCalculator)
            .setIdentifier(identifier)
        // Set display page and platform to exercise platform filtering.
        context.setDisplayPage(LayoutElement.DisplayPage.CATEGORY_PAGE)
        context.setPlatform(LayoutElement.Platform.APP)

        val layoutCalculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)

        val fetchedRecommenderData =
            FetchedRecommenderDataFromDbProducer.FetchedRecommenderData(recommenderData = listOf(), needRegeneration = false)

        val allowedNullPlatform = PlatformRecommenderData(
            identifier = "null_platform",
            recommenderClassName = "RecommenderNull",
            platform = null,
        )
        val allowedAppPlatform = PlatformRecommenderData(
            identifier = "app_platform",
            recommenderClassName = "RecommenderApp",
            platform = ComponentPlatform.APP,
        )
        val disallowedWebPlatform = PlatformRecommenderData(
            identifier = "web_platform",
            recommenderClassName = "RecommenderWeb",
            platform = ComponentPlatform.WEB,
        )

        val calculatedRecommenderData: List<RecommenderData> = listOf(
            allowedNullPlatform,
            allowedAppPlatform,
            disallowedWebPlatform,
        )

        every { asyncExecutor.execute(any()) } answers {
            firstArg<() -> Unit>().invoke()
        }

        val result = producer.produces(
            context = context,
            layoutCalculatorContext = layoutCalculatorContext,
            fetchedRecommenderData = fetchedRecommenderData,
            calculatedRecommenderData = calculatedRecommenderData,
            identifierBasedRecommenders = listOf(),
        )

        // Only the null-platform and matching APP-platform data should remain.
        assertThat(result).containsExactly(allowedNullPlatform, allowedAppPlatform)
    }

    private class TestLayoutCompilerContext(
        private val layoutCalculator: LayoutCalculator,
    ) : UnimplementedLayoutCompilerContext() {

        override val requestInformation: RequestInformation =
            RequestInformation(
                method = "GET",
                headers = Headers.headersOf(),
                decodedQueryParams = QueryParameters.EMPTY,
                rawQueryString = null,
                ipAddress = null,
                currentUrl = "https://example.com/".toHttpUrlOrNull()!!,
                userAgent = null,
                cookies = listOf(),
            )

        override fun getLayoutCalculator(): LayoutCalculator = layoutCalculator
    }

    private data class SimpleRecommenderData(
        override val identifier: String?,
        override val recommenderClassName: String?,
        override val onClickEventName: String?,
        override val type: ComponentType?,
    ) : RecommenderData

    private data class PlatformRecommenderData(
        override val identifier: String?,
        override val recommenderClassName: String?,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = ComponentType.BUTTON,
        override val platform: ComponentPlatform?,
    ) : RecommenderDataWithPlatform
}
