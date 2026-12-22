package com.faire.layout.actions.logged_out

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSessionLocationProvider.Companion.COUNTRY_OVERRIDE_HEADER
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.layout.OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypePagePopularProductsLayoutElementRecommender
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.proto.data.RetailerNuxGeo
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.nux.NuxGlobalGoogleStoreTypeProductRecommendationsWithFallbackDataProvider
import com.faire.retailers.nux.NuxGoogleStoreTypeRecommendationKey
import com.faire.tasks.TestTaskRunner
import com.faire.taxonomy.GoogleStoreTypeCategoryMappingProvider
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver

    @Inject
    private lateinit var nuxGlobalGoogleStoreTypeProductRecommendationsWithFallbackDataProvider:
        NuxGlobalGoogleStoreTypeProductRecommendationsWithFallbackDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var googleStoreTypeCategoryMappingProvider: GoogleStoreTypeCategoryMappingProvider

    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        retailerUserTester = retailerUserTesterFactory.create()
        googleStoreTypeSlugResolver.invalidate()
        // The subcategory carousel and top-GMV brands grid recommenders both query this table;
        // create it so the fake DynamoDB client does not throw when the recommenders run during
        // a request. The table is left empty for tests that only assert the wiring or the
        // popular-products carousel.
        faireDynamoDBClient.createTable(
            tableName = GoogleStoreTypeCategoryMappingProvider.TABLE_NAME,
            key = DynamoDBKeySchema(
                partitionKeyName = GoogleStoreTypeCategoryMappingProvider.PARTITION_KEY,
                sortKeyName = GoogleStoreTypeCategoryMappingProvider.SORT_KEY,
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )
        googleStoreTypeCategoryMappingProvider.invalidateAllCategoriesForStoreType("clothing store")
    }

    @Test
    fun `returns a successful response with a request id for a logged-out user`() {
        val response = anonymousUserTester.apiLoggedOutStoreTypePage(
            LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = "clothing-store"),
        )

        assertThat(response.requestId).isNotBlank()
        // The recommender returns null when no recommendations exist for the slug + geo, so the
        // response is empty. This test asserts the wiring round-trips cleanly (no DI failures,
        // no IllegalArgumentException in LayoutImpressionsRecorder.getPathByDisplayPage, etc.).
        assertThat(response.layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [JobRequiresOptInForTest.Category.LAYOUT])
    fun `records product impressions and an impression request for the popular products carousel`() {
        val store = "clothing store"
        testSetupHelper.createGoogleStoreType(googleStoreType = store, googleStoreTypePluralForm = null)

        val brand = testSetupHelper.createBrand()
        // Seed 15 tokens to confirm the recommender caps the carousel at the max-tile limit (12).
        val productTokens = List(15) { testSetupHelper.createProductForBrand(brand.token).token }
        dataProviderTester.insertIntoDynamo(
            nuxGlobalGoogleStoreTypeProductRecommendationsWithFallbackDataProvider,
            mapOf(NuxGoogleStoreTypeRecommendationKey(store, RetailerNuxGeo.NA) to productTokens),
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val response = anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(COUNTRY_OVERRIDE_HEADER to Country.USA.iso3166alpha3.name),
        ) {
            anonymousUserTester.apiLoggedOutStoreTypePage(
                LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = "clothing-store"),
            )
        }

        val expectedTokens = productTokens.take(LoggedOutStoreTypePagePopularProductsLayoutElementRecommender.MAX_TILES).map { it.id }
        val carousel = response.layoutElements.single {
            it.onClickEventName == LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL
        }
        assertThat(carousel.layoutElementData).hasSize(LoggedOutStoreTypePagePopularProductsLayoutElementRecommender.MAX_TILES)
        assertThat(carousel.layoutElementData.mapNotNull { it.leanProductWithBrandTile?.product?.product?.token })
            .containsExactlyInAnyOrderElementsOf(expectedTokens)
        assertThat(
            carousel.loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer,
        ).isEqualTo(ProductSurfaceContainer.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL)

        val carouselImpressionPath =
            "/logged-out-store-type-page/$LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL"
        with(impressionTester.getProductImpressions().filter { it.path == carouselImpressionPath }) {
            assertThat(map { it.productToken }).containsExactlyInAnyOrderElementsOf(expectedTokens)
            assertThat(this).allSatisfy { impression ->
                assertThat(impression.requestId).isEqualTo(response.requestId)
                assertThat(impression.productSurfaceContainer)
                    .isEqualTo(ProductSurfaceContainer.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL)
            }
        }

        with(impressionTester.getImpressionRequests().filter { it.path == "/logged-out-store-type-page" }) {
            assertThat(this).hasSize(1)
            assertThat(single().requestId).isEqualTo(response.requestId)
            assertThat(single().productSurfaceContainers)
                .contains(ProductSurfaceContainer.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL.name)
        }
    }

    @Test
    fun `rejects logged-in retailers with forbidden`() {
        assertThatThrownBy {
            retailerUserTester.apiLoggedOutStoreTypePage(
                LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = "clothing-store"),
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("only for logged out users")
    }

    @Test
    fun `rejects requests without a googleStoreTypeSlug`() {
        assertThatThrownBy {
            anonymousUserTester.apiLoggedOutStoreTypePage(LoggedOutStoreTypePageLayoutRequest())
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("googleStoreTypeSlug")
    }

    @Test
    fun `rejects requests with a slug exceeding the maximum length`() {
        val tooLongSlug = "a".repeat(129)

        assertThatThrownBy {
            anonymousUserTester.apiLoggedOutStoreTypePage(
                LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = tooLongSlug),
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("maximum length")
    }
}
