package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.scenario.TestScenarioRunner
import com.faire.search.client.utils.RequestContainerNames.DISCOVER_PAGE_CONTAINER_NAME
import com.faire.seo.providers.internal_pipeline.QueryToCategoryMappingProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutFetchSearchPageProductTilesShouldShowVerticalImageryTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    private val discoverQueryString = "jeans"
    private val apparelCategory = "women|apparel|outerwear"

    @BeforeEach
    fun setUpCategories() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
    }

    @Test
    fun `shouldShowVerticalImagery returns true for apparel category`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        dataProviderTester.loadFromFileLines<QueryToCategoryMappingProvider>(
            "US\t$discoverQueryString\t$apparelCategory\t0\t2024-06-03 05:50:17.178544",
        )
        assertThat(
            anonymousUser.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    query = discoverQueryString,
                    containerName = DISCOVER_PAGE_CONTAINER_NAME,
                    paginationData = RequestPaginationData(
                        pageNumber = 1,
                        pageSize = 10,
                    ),
                ),
            ).shouldShowVerticalImagery,
        ).isTrue()
    }

    @Test
    fun `shouldShowVerticalImagery returns false for non-apparel category`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        dataProviderTester.loadFromFileLines<QueryToCategoryMappingProvider>(
            "US\t$discoverQueryString\thome_living|bedding|pillows\t0\t2024-06-03 05:50:17.178544",
        )
        assertThat(
            anonymousUser.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    query = discoverQueryString,
                    containerName = DISCOVER_PAGE_CONTAINER_NAME,
                    paginationData = RequestPaginationData(
                        pageNumber = 1,
                        pageSize = 10,
                    ),
                ),
            ).shouldShowVerticalImagery,
        ).isFalse()
    }

    @Test
    fun `shouldShowVerticalImagery returns false for search page`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        dataProviderTester.loadFromFileLines<QueryToCategoryMappingProvider>(
            "US\t$discoverQueryString\t$apparelCategory\t0\t2024-06-03 05:50:17.178544",
        )
        assertThat(
            anonymousUser.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    query = discoverQueryString,
                    paginationData = RequestPaginationData(
                        pageNumber = 1,
                        pageSize = 10,
                    ),
                ),
            ).shouldShowVerticalImagery,
        ).isFalse()
    }

    @Test
    fun `shouldShowVerticalImagery returns false for unmapped category`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThat(
            anonymousUser.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    query = discoverQueryString,
                    containerName = DISCOVER_PAGE_CONTAINER_NAME,
                    paginationData = RequestPaginationData(
                        pageNumber = 1,
                        pageSize = 10,
                    ),
                ),
            ).shouldShowVerticalImagery,
        ).isFalse()
    }
}
