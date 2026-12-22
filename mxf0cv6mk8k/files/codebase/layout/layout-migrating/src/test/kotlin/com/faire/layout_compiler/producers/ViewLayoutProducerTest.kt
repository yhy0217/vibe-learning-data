package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.ImpressionsRecorder
import com.faire.events.LayoutElementImpression
import com.faire.events.NoopImpressionsRecorder
import com.faire.layout.ResponsiveValue
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.events.LayoutImpressionsRecorder
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.retailers.free_shipping.ImpressionSetting
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.FakeSettings
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

private const val REQUEST_ID = "view-layout-producer-test-request"
private const val SLOT_COMPONENT_NAME = "slot_component"
private const val PREFIX_COMPONENT_NAME = "prefix_divider"
private const val SUFFIX_COMPONENT_NAME = "suffix_divider"
private const val COMPONENT_TYPE = "CAROUSEL"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ViewLayoutProducerTest {
    private val impressionsRecorder = FakeImpressionsRecorder()
    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val layoutImpressionsRecorder = LayoutImpressionsRecorder(
        actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
            every { getIfInScope() } returns null
        },
        clock = Clock(),
        impressionsRecorder = impressionsRecorder,
        sessionDataProvider = object : SessionDataProvider {
            override fun get(): SessionData = sessionData
            override fun getOrThrow(): SessionData = sessionData
        },
        settings = FakeSettings.create(definitions = setOf(ImpressionSetting)),
        gson = Gson(),
    )
    private val producer = ViewLayoutProducer(layoutImpressionsRecorder)

    private val original = namedComponent(SLOT_COMPONENT_NAME)
    private val prefix = namedComponent(PREFIX_COMPONENT_NAME)
    private val suffix = namedComponent(SUFFIX_COMPONENT_NAME)

    @Test
    fun `renders recommender components unchanged under default decorateRecommenderComponents`() {
        val viewLayout = render(TestLayoutCompiler(), mapOf(TestRecommender::class to listOf(original)))

        assertThat(renderedNames(viewLayout)).containsExactly(SLOT_COMPONENT_NAME)
        assertThat(impressionsRecorder.recordedLayoutNames).containsExactly(SLOT_COMPONENT_NAME)
    }

    @Test
    fun `applies compiler decorateRecommenderComponents before rendering and impression recording`() {
        val compiler = TestLayoutCompiler { _, recommenderClass, components ->
            if (recommenderClass == TestRecommender::class) listOf(prefix) + components + suffix else components
        }

        val viewLayout = render(compiler, mapOf(TestRecommender::class to listOf(original)))

        assertThat(renderedNames(viewLayout))
            .containsExactly(PREFIX_COMPONENT_NAME, SLOT_COMPONENT_NAME, SUFFIX_COMPONENT_NAME)
        assertThat(impressionsRecorder.recordedLayoutNames)
            .containsExactly(PREFIX_COMPONENT_NAME, SLOT_COMPONENT_NAME, SUFFIX_COMPONENT_NAME)
    }

    @Test
    fun `skips decorateRecommenderComponents when a recommender produced no components`() {
        var decoratorCalls = 0
        val compiler = TestLayoutCompiler { _, _, components ->
            decoratorCalls += 1
            listOf(prefix) + components + suffix
        }

        val viewLayout = render(compiler, mapOf(TestRecommender::class to listOf()))

        assertThat(decoratorCalls).isEqualTo(0)
        assertThat(viewLayout.renderedComponents()).isEmpty()
        assertThat(impressionsRecorder.recordedLayoutNames).isEmpty()
    }

    private fun renderedNames(viewLayout: ViewLayout): List<String?> {
        return viewLayout.renderedComponents().map { it.loggingData?.componentName }
    }

    private fun render(
        compiler: LayoutCompiler<ViewLayout>,
        componentsByRecommender: Map<KClass<out ComponentRecommender<*, *>>, List<Component>>,
    ): ViewLayout {
        val context = UnimplementedLayoutCompilerContext()
            .setLayoutCompiler(compiler)
            .setDisplayPage(DisplayPage.BRAND_PAGE)
            .setRequestId(REQUEST_ID)
        val recommenderComponents = RecommenderComponents(
            orderedComponents = componentsByRecommender.values.flatten(),
            componentsByRecommenderClass = componentsByRecommender,
            productImpressionBadgesByImpressionId = mapOf(),
        )
        return producer.produces(context, recommenderComponents)
    }

    private fun namedComponent(name: String): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentName = name,
                componentType = COMPONENT_TYPE,
            ),
        )
    }

    private class FakeImpressionsRecorder : ImpressionsRecorder by NoopImpressionsRecorder {
        val recordedLayoutNames = mutableListOf<String>()

        override fun recordLayoutImpression(layoutElementImpression: LayoutElementImpression) {
            recordedLayoutNames.add(layoutElementImpression.name)
        }
    }

    private object TestSource : RecommenderSource() {
        val slot = source { recommender<TestRecommender>() }
    }

    private class TestRecommender : ComponentProducerRecommender<TestData>() {
        override fun convert(
            context: LayoutCompilerContext,
            data: TestData,
            batch: TileBatch,
        ): List<Component> = listOf()
    }

    private data class TestData(
        override val recommenderClassName: String? = null,
    ) : RecommenderData {
        override val identifier: String? = null
        override val onClickEventName: String? = null
        override val type: ComponentType? = null
    }

    private class TestLayoutCompiler(
        private val decorator: (
            LayoutCompilerContext,
            KClass<out ComponentRecommender<*, *>>,
            List<Component>,
        ) -> List<Component> = { _, _, components -> components },
    ) : LayoutCompiler<ViewLayout>(
        displayPage = DisplayPage.BRAND_PAGE,
        displayPageType = DisplayPageType.BRAND_DETAILS_PAGE,
        badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
    ) {
        override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
            return pageTemplate(TestSource) { recs, _ ->
                stackSection(
                    isRequiredForInteractivity = true,
                    style = null,
                    rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
                ) {
                    componentGroup(recs.slot)
                }
            }
        }

        override fun decorateRecommenderComponents(
            context: LayoutCompilerContext,
            recommenderClass: KClass<out ComponentRecommender<*, *>>,
            components: List<Component>,
        ): List<Component> = decorator(context, recommenderClass, components)
    }
}
