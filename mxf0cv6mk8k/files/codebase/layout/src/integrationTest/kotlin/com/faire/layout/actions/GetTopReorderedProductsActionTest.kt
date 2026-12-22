package com.faire.layout.actions

import com.faire.badges.TopReorderedListSetting.TOP_REORDERED_LIST_PAGE_XP_260924
import com.faire.catalogs.products.ProductEvent
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.top_reordered.GetTopReorderedProductsRequest
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.PageState
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.UnavailableReason
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DataSetDynamoEntry
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BADGES)
@MiskTest(startService = true)
internal class GetTopReorderedProductsActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var rankedProducts: List<ProductEvent>

    private val tableName by lazy { TOP_REORDERED_PRODUCTS_BY_CATEGORY_TABLE.getTableName(env) }

    @BeforeEach
    fun setUp() {
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = C1_PATH_IDENTIFIER,
            urlId = C1_URL_ID,
            englishDisplayName = "Home Decor",
            treeLevel = 1,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = C2_PATH_IDENTIFIER,
            urlId = C2_URL_ID,
            englishDisplayName = "Top Reordered Soaps",
            parentNodePathIdentifier = C1_PATH_IDENTIFIER,
            treeLevel = 2,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )

        val brand = testSetupHelper.createBrand(name = "Soap Co")
        rankedProducts = (1..12).map { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        faireDynamoDBClient.createTable(
            tableName = tableName,
            key = DynamoDBKeySchema(
                partitionKeyName = TOP_REORDERED_PRODUCTS_BY_CATEGORY_TABLE.partitionKey,
                sortKeyName = RUN_RANK,
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )
        for ((index, product) in rankedProducts.withIndex()) { putRank(rank = index + 1L, product = product) }
        putPointer()

        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `serves a page of the category's ranked products`() {
        val response = retailerUser.getTopReorderedProducts(request(pageNumber = 1))

        with(response) {
            assertThat(pageState).isEqualTo(PageState.AVAILABLE)
            assertThat(header_?.categoryPathIdentifier).isEqualTo(C2_PATH_IDENTIFIER)
            assertThat(header_?.title?.segments?.single()?.content).isEqualTo("Top Reordered Soaps")
            assertThat(pagination).isEqualTo(PaginationData(pageNumber = 1, pageSize = 5, pageCount = 3, totalResults = 12))
            assertThat(products.map { it.rank }).containsExactly(1L, 2L, 3L, 4L, 5L)
            assertThat(products.map { it.tile?.product?.token })
                .containsExactlyElementsOf(rankedProducts.take(5).map { it.token.id })
            assertThat(brandsByToken.values.map { it.name }).containsExactly("Soap Co")
            assertThat(dataAsOf).isEqualTo(DATA_AS_OF)
        }
    }

    @Test
    fun `records tile impressions at each product's rank under the response's request`() {
        val response = retailerUser.getTopReorderedProducts(request(pageNumber = 2))

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(path).isEqualTo("layout-top-reordered-products")
            assertThat(requestId).isEqualTo(response.requestId)
        }
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.requestId }).containsOnly(response.requestId)
        assertThat(productImpressions.map { it.impressionId })
            .containsExactlyInAnyOrderElementsOf(response.products.map { it.tile?.product?.impressionId })
        assertThat(productImpressions.associate { it.productToken to it.position }).containsExactlyInAnyOrderEntriesOf(
            (6..10).associate { rank -> rankedProducts[rank - 1].token.id to rank },
        )
    }

    @Test
    fun `control retailer is not enabled`() {
        settingsMutator.writeSingleValue(TOP_REORDERED_LIST_PAGE_XP_260924, false)

        val response = retailerUser.getTopReorderedProducts(request())

        with(response) {
            assertThat(pageState).isEqualTo(PageState.UNAVAILABLE)
            assertThat(unavailableReason).isEqualTo(UnavailableReason.NOT_ENABLED)
            assertThat(header_).isNull()
        }
    }

    private fun request(pageNumber: Long? = null): GetTopReorderedProductsRequest = GetTopReorderedProductsRequest(
        categoryUrlPath = "$C1_URL_ID/$C2_URL_ID",
        pagination = pageNumber?.let { RequestPaginationData(pageNumber = it, pageSize = PAGE_SIZE) },
    )

    private fun putPointer() {
        faireDynamoDBClient.putItem(
            tableName = tableName,
            key = TOP_REORDERED_PRODUCTS_BY_CATEGORY_TABLE.getDynamoDBKey(C2_PATH_IDENTIFIER, "#META"),
            attributes = mapOf(
                RUN_ID to CURRENT_RUN,
                "data_as_of" to DATA_AS_OF,
                "count_top_20" to 12L,
            ),
        )
    }

    private fun putRank(rank: Long, product: ProductEvent) {
        faireDynamoDBClient.putItem(
            tableName = tableName,
            key = TOP_REORDERED_PRODUCTS_BY_CATEGORY_TABLE.getDynamoDBKey(C2_PATH_IDENTIFIER, "%s#%06d".format(CURRENT_RUN, rank)),
            attributes = mapOf(
                "product_token" to product.token.id,
                "c2_rank" to rank,
                "reorder_rate_percentile" to rank / 100.0,
                RUN_ID to CURRENT_RUN,
            ),
        )
    }
}

private const val C1_PATH_IDENTIFIER = "home_living"
private const val C1_URL_ID = "home-decor"
private const val C2_PATH_IDENTIFIER = "home_living|top_reordered_soaps"
private const val C2_URL_ID = "top-reordered-soaps"
private const val CURRENT_RUN = "scheduled__2026-09-21T06:00:00+00:00"
private const val DATA_AS_OF = "2026-09-28"
private const val PAGE_SIZE = 5L
private const val RUN_ID = "run_id"
private const val RUN_RANK = "run_rank"
private val TOP_REORDERED_PRODUCTS_BY_CATEGORY_TABLE = DataSetDynamoEntry(
    tableName = "shared.top_reordered_products_by_category",
    partitionKey = "category_path_identifier",
    sortKey = RUN_RANK,
)
