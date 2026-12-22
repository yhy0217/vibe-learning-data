package com.faire.layout.actions.seo

import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.search.TestSearchServiceClient
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TEST_QUERY = "candles"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageSduiActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `discover page get view layout returns empty content when no query provided`() {
        val viewLayout = anonymousUserTester.getDiscoverPageSDUI()

        assertThat(viewLayout.content).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `discover page get view layout returns hero banner for query`() {
        val viewLayout = anonymousUserTester.getDiscoverPageSDUI(query = TEST_QUERY)

        with(viewLayout) {
            assertThat(loggingData?.viewDisplayPage).isEqualTo(DisplayPageType.SEO_DISCOVER_PAGE)
            assertThat(loggingData?.viewInstanceIdentifier).isEqualTo("${TEST_QUERY}null")
            assertThat(loggingData?.requestId).isNotNull()
            assertThat(content).isNotEmpty()
            assertThat(renderedComponents().map { it.loggingData?.componentName })
                .contains(OnClickEventNames.DISCOVER_PAGE_HERO_BANNER)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `discover page get view layout accepts brandToken without query`() {
        val brand = testSetupHelper.createBrand(name = "Acme Candles")
        val brandProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token,
            productTokens = brandProducts.map { it.token },
        )

        val viewLayout = anonymousUserTester.getDiscoverPageSDUI(brandToken = brand.token.id)

        with(viewLayout) {
            assertThat(loggingData?.viewDisplayPage).isEqualTo(DisplayPageType.SEO_DISCOVER_PAGE)
            assertThat(content).isNotEmpty()
        }

        assertThat(searchServiceClient.getAllPreviousSearchProductsRequests())
            .noneMatch { it.queryProductsRequest?.filterKeys?.isEmpty() == true }
        with(searchServiceClient.getPreviousSearchBrandProductsRequest()!!) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(paginationData!!.pageSize).isEqualTo(11L)
        }
    }
}
