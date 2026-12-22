package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.FakeLayoutService
import com.faire.layout.LayoutService
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.generation.PriorityLayoutCalculatorV2Job
import com.faire.misk.web.WebActionHandlerTester
import com.faire.proto.data.GenerateLayoutElementRequest
import com.faire.proto.data.LayoutElement
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.javaMethod

private const val POST_METHOD = "POST"
private const val GENERATE_PAGE_LAYOUT_PATH = "/api/v3/layout/generate-page-layout"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GeneratePageLayoutV3ActionTest {

    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<LayoutService>().to<FakeLayoutService>()
                            install(WebActionHandlerTester.Module)
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var webActionHandlerTester: WebActionHandlerTester

    @Inject
    private lateinit var action: GeneratePageLayoutV3Action

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var layoutService: FakeLayoutService

    @Test
    fun `POST endpoint should go to the correct handler`() {
        assertThat(
            webActionHandlerTester.handlerFor(POST_METHOD, GENERATE_PAGE_LAYOUT_PATH),
        ).isEqualTo(GeneratePageLayoutV3Action::generatePageLayout.javaMethod)
    }

    @Test
    fun `POST endpoint supports protobuf response type`() {
        val headers = Headers.headersOf("Accept", APPLICATION_PROTOBUF)
        assertThat(
            webActionHandlerTester.handlerFor(POST_METHOD, GENERATE_PAGE_LAYOUT_PATH, headers),
        ).isEqualTo(GeneratePageLayoutV3Action::generatePageLayout.javaMethod)
    }

    @Test
    fun `updateInApi=false publishes PriorityLayoutCalculatorV2Job for homepage`() {
        val testJobPublisher = jobPublisher as TestJobPublisher

        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = "re_test",
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                updateInApi = false,
            ),
        )

        assertThat(testJobPublisher.publishedJobsCount<PriorityLayoutCalculatorV2Job>()).isEqualTo(1)
        val job = testJobPublisher.mostRecentPublishedJob<PriorityLayoutCalculatorV2Job>()
        assertThat(job.identifier).isEqualTo("re_test")
        assertThat(job.displayPage).isEqualTo(LayoutElement.DisplayPage.HOMEPAGE)
        assertThat(job.refreshThresholdHours).isEqualTo(12)
        assertThat(job.localeKey).isNull()
        assertThat(layoutService.generatePageLayoutCallCount).isEqualTo(0)
    }

    @Test
    fun `updateInApi=false with forceUpdate=true sets refreshThresholdHours to 0`() {
        val testJobPublisher = jobPublisher as TestJobPublisher

        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = "re_test",
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                updateInApi = false,
                forceUpdate = true,
            ),
        )

        val job = testJobPublisher.mostRecentPublishedJob<PriorityLayoutCalculatorV2Job>()
        assertThat(job.refreshThresholdHours).isEqualTo(0)
        assertThat(layoutService.generatePageLayoutCallCount).isEqualTo(0)
    }

    @Test
    fun `updateInApi=true calls layoutService generatePageLayout synchronously`() {
        val testJobPublisher = jobPublisher as TestJobPublisher

        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = "re_test",
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                updateInApi = true,
            ),
        )

        assertThat(testJobPublisher.publishedJobsCount<PriorityLayoutCalculatorV2Job>()).isEqualTo(0)
        assertThat(layoutService.generatePageLayoutCallCount).isEqualTo(1)
        assertThat(layoutService.lastDisplayPage).isEqualTo(LayoutElement.DisplayPage.HOMEPAGE)
        assertThat(layoutService.lastIdentifier).isEqualTo("re_test")
        assertThat(layoutService.lastRecommenderClassesToRefresh).isNull()
    }

    @Test
    fun `updateInApi=null calls layoutService generatePageLayout synchronously`() {
        val testJobPublisher = jobPublisher as TestJobPublisher

        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = "re_test",
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
            ),
        )

        assertThat(testJobPublisher.publishedJobsCount<PriorityLayoutCalculatorV2Job>()).isEqualTo(0)
        assertThat(layoutService.generatePageLayoutCallCount).isEqualTo(1)
    }

    @Test
    fun `updateInApi=true splits recommenderClassName and passes to layoutService`() {
        action.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = "re_test",
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                updateInApi = true,
                recommenderClassName = "ClassA,ClassB",
            ),
        )

        assertThat(layoutService.lastRecommenderClassesToRefresh).containsExactlyInAnyOrder("ClassA", "ClassB")
    }

    @Test
    fun `returns bad request when identifier is missing`() {
        assertThatThrownBy {
            action.generatePageLayout(
                GenerateLayoutElementRequest(
                    displayPage = LayoutElement.DisplayPage.HOMEPAGE,
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `returns bad request when displayPage is missing`() {
        assertThatThrownBy {
            action.generatePageLayout(
                GenerateLayoutElementRequest(
                    identifier = "re_test",
                ),
            )
        }.isBadRequest()
    }
}
