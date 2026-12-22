package com.faire.layout.trends

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TREND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbTrend
import com.faire.layout.users.AdminUserTester
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.CreateOrUpdateTrendRequest
import com.faire.proto.data.Image
import com.faire.proto.data.ListTrendsRequest
import com.faire.proto.data.Trend
import com.faire.proto.data.TrendImage
import com.faire.proto.data.TrendProduct
import com.faire.proto.data.TrendQuote
import com.faire.proto.data.TrendStat
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class TrendsIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbTrendFactory: DbTrend.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private val adminUserTester by lazy { adminUserTesterFactory.create() }

    @Test
    fun `create trend with all subclasses persists correctly in database`() {
        val trendToken = Token.generate<TREND>()
        val productToken = Token.generate<PRODUCT>()

        // Create the trend with all its subclasses using the helper method
        val createdTrendId = createTrendWithAllData(trendToken, productToken)

        // Fetch the trend from database using the returned ID
        transactor.callReplicaReadOnly { session ->
            val retrievedTrend = session.get(DbTrend::class.java, createdTrendId)

            // Assert main trend properties
            assertThat(retrievedTrend).isNotNull()
            assertThat(retrievedTrend!!.token).isEqualTo(trendToken)
            assertThat(retrievedTrend.title).isEqualTo("Test Trend Title")
            assertThat(retrievedTrend.description).isEqualTo("This is a detailed description of the test trend")
            assertThat(retrievedTrend.headerImageUrl).isEqualTo("https://example.com/header.jpg")
            assertThat(retrievedTrend.headerImageWidth).isEqualTo(1200L)
            assertThat(retrievedTrend.headerImageHeight).isEqualTo(600L)
            assertThat(retrievedTrend.imageCaption).isEqualTo("Header image showing the latest trend")
            assertThat(retrievedTrend.descriptionTitle).isEqualTo("Description Section")
            assertThat(retrievedTrend.descriptionBody).isEqualTo("This detailed body text explains the significance and impact of this emerging trend in the marketplace.")
            assertThat(retrievedTrend.headlineDataTitle).isEqualTo("Key Data Points")
            assertThat(retrievedTrend.headlineDataBody).isEqualTo("These statistics demonstrate the measurable impact and growth potential of this trend across various market segments.")
            assertThat(retrievedTrend.statsSource).isEqualTo("Market Research Institute, Industry Analytics Report 2024")
            assertThat(retrievedTrend.isActive).isTrue()

            // Assert quotes are persisted
            assertThat(retrievedTrend.quotes).hasSize(2)
            val quotes = retrievedTrend.quotes.sortedBy { it.orderIndex }
            assertThat(quotes[0].title).isEqualTo("Expert Quote")
            assertThat(quotes[0].description).isEqualTo("This trend is absolutely revolutionary according to industry experts.")
            assertThat(quotes[0].orderIndex).isEqualTo(0)
            assertThat(quotes[1].title).isEqualTo("Customer Testimonial")
            assertThat(quotes[1].description).isEqualTo("Our customers love this trend and have seen amazing results.")
            assertThat(quotes[1].orderIndex).isEqualTo(1)

            // Assert stats are persisted
            assertThat(retrievedTrend.stats).hasSize(2)
            val stats = retrievedTrend.stats.sortedBy { it.orderIndex }
            assertThat(stats[0].bigNumber).isEqualTo("85%")
            assertThat(stats[0].direction).isEqualTo(TrendStat.Direction.UP)
            assertThat(stats[0].description).isEqualTo("Increase in customer satisfaction")
            assertThat(stats[0].orderIndex).isEqualTo(0)
            assertThat(stats[1].bigNumber).isEqualTo("2.5x")
            assertThat(stats[1].direction).isEqualTo(TrendStat.Direction.UP)
            assertThat(stats[1].description).isEqualTo("Growth in market adoption")
            assertThat(stats[1].orderIndex).isEqualTo(1)

            // Assert images are persisted
            assertThat(retrievedTrend.images).hasSize(2)
            val images = retrievedTrend.images.sortedBy { it.orderIndex }
            assertThat(images[0].url).isEqualTo("https://example.com/image1.jpg")
            assertThat(images[0].caption).isEqualTo("Primary trend visualization")
            assertThat(images[0].orderIndex).isEqualTo(0)
            assertThat(images[1].url).isEqualTo("https://example.com/image2.jpg")
            assertThat(images[1].caption).isEqualTo("Secondary supporting image")
            assertThat(images[1].orderIndex).isEqualTo(1)

            // Assert products are persisted
            assertThat(retrievedTrend.products).hasSize(1)
            assertThat(retrievedTrend.products[0].productToken).isEqualTo(productToken)
            assertThat(retrievedTrend.products[0].orderIndex).isEqualTo(0)
        }
    }

    @Test
    fun `listTrends returns empty list when no trends exist`() {
        val response = adminUserTester.listTrends(ListTrendsRequest())
        assertThat(response.trends).isEmpty()
    }

    @Test
    fun `creates and retrieves trends correctly`() {
        // Test with minimal trend first
        val simpleTrend = Trend(
            title = "Simple Test Trend",
            description = "Simple description",
            isActive = true,
        )

        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = simpleTrend))
        val createdTrend = createResponse.trend!!

        assertThat(createdTrend.title).isEqualTo("Simple Test Trend")

        val retrieveResponse = adminUserTester.getTrend(createdTrend.token!!.toToken())
        val retrievedTrend = retrieveResponse.trend!!
        assertThat(retrievedTrend.title).isEqualTo("Simple Test Trend")
    }

    @Test
    fun `updateTrend updates all properties and child entities with proper ordering`() {
        // Create a trend first using the service
        val trendProto = createSampleTrend()
        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = trendProto))
        val createdTrend = createResponse.trend!!
        val trendToken = createdTrend.token!!.toToken<TREND>()

        // Create updated trend data with different ordering
        val updatedTrendProto = Trend(
            title = "Updated Title",
            description = "Updated Description",
            headerImage = Image(
                url = "https://example.com/updated-header.jpg",
                width = 1000L,
                height = 500L,
            ),
            imageCaption = "Updated caption",
            isActive = false,
            quotes = listOf(
                TrendQuote(
                    title = "Updated Quote 1",
                    description = "This is the first updated quote",
                ),
                TrendQuote(
                    title = "Updated Quote 2",
                    description = "This is the second updated quote",
                ),
                TrendQuote(
                    title = "Updated Quote 3",
                    description = "This is a new third quote",
                ),
            ),
            stats = listOf(
                TrendStat(
                    bigNumber = "200%",
                    direction = TrendStat.Direction.UP,
                    description = "Updated stat 1",
                ),
            ),
            images = listOf(),
            products = listOf(),
        )

        val updateResponse = adminUserTester.updateTrend(trendToken, CreateOrUpdateTrendRequest(trend = updatedTrendProto))
        val updatedTrend = updateResponse.trend!!

        // Verify main properties were updated
        assertThat(updatedTrend.token).isEqualTo(trendToken.id)
        assertThat(updatedTrend.title).isEqualTo("Updated Title")
        assertThat(updatedTrend.description).isEqualTo("Updated Description")
        assertThat(updatedTrend.headerImage?.url).isEqualTo("https://example.com/updated-header.jpg")
        assertThat(updatedTrend.headerImage?.width).isEqualTo(1000L)
        assertThat(updatedTrend.headerImage?.height).isEqualTo(500L)
        assertThat(updatedTrend.imageCaption).isEqualTo("Updated caption")
        assertThat(updatedTrend.isActive).isFalse()

        // Verify child entities were updated with proper ordering
        assertThat(updatedTrend.quotes).hasSize(3)
        assertThat(updatedTrend.quotes[0].title).isEqualTo("Updated Quote 1")
        assertThat(updatedTrend.quotes[1].title).isEqualTo("Updated Quote 2")
        assertThat(updatedTrend.quotes[2].title).isEqualTo("Updated Quote 3")

        assertThat(updatedTrend.stats).hasSize(1)
        assertThat(updatedTrend.stats[0].bigNumber).isEqualTo("200%")
        assertThat(updatedTrend.stats[0].direction).isEqualTo(TrendStat.Direction.UP)

        assertThat(updatedTrend.images).isEmpty()
        assertThat(updatedTrend.products).isEmpty()
    }

    @Test
    fun `listTrends returns only active trends`() {
        val activeTrend = Trend(
            title = "Active Trend",
            description = "This trend is active",
            isActive = true,
        )
        val inactiveTrend = Trend(
            title = "Inactive Trend",
            description = "This trend is inactive",
            isActive = false,
        )

        adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = activeTrend))
        adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = inactiveTrend))

        val listResponse = adminUserTester.listTrends(ListTrendsRequest())
        assertThat(listResponse.trends).hasSize(1)
        assertThat(listResponse.trends[0].title).isEqualTo("Active Trend")
        assertThat(listResponse.trends[0].isActive).isTrue()
    }

    @Test
    fun `updateTrend throws exception for non-existent token`() {
        val nonExistentToken = Token.generate<TREND>()
        val trendProto = Trend(
            title = "Updated Trend",
            description = "Updated description",
            isActive = true,
        )

        assertThatThrownBy {
            adminUserTester.updateTrend(nonExistentToken, CreateOrUpdateTrendRequest(trend = trendProto))
        }.isInstanceOf(RuntimeException::class.java)
    }

    @Test
    fun `createTrend handles null isActive as false`() {
        val trendWithNullIsActive = Trend(
            title = "Test Trend",
            description = "Test description",
            isActive = null,
        )

        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = trendWithNullIsActive))
        val createdTrend = createResponse.trend!!

        assertThat(createdTrend.isActive).isFalse()

        val listResponse = adminUserTester.listTrends(ListTrendsRequest())
        assertThat(listResponse.trends).isEmpty()
    }

    @Test
    fun `updateTrend handles null isActive as false`() {
        val originalTrend = Trend(
            title = "Original Trend",
            description = "Original description",
            isActive = true,
        )
        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = originalTrend))
        val createdTrend = createResponse.trend!!
        val trendToken = createdTrend.token!!.toToken<TREND>()

        val updateWithNullIsActive = Trend(
            title = "Updated Trend",
            description = "Updated description",
            isActive = null,
        )

        val updateResponse = adminUserTester.updateTrend(trendToken, CreateOrUpdateTrendRequest(trend = updateWithNullIsActive))
        val updatedTrend = updateResponse.trend!!

        assertThat(updatedTrend.isActive).isFalse()

        val listResponse = adminUserTester.listTrends(ListTrendsRequest())
        assertThat(listResponse.trends).isEmpty()
    }

    @Test
    fun `createTrend handles empty child collections correctly`() {
        val trendWithEmptyCollections = Trend(
            title = "Empty Collections Trend",
            description = "Test with empty collections",
            isActive = true,
            quotes = listOf(),
            stats = listOf(),
            images = listOf(),
            products = listOf(),
        )

        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = trendWithEmptyCollections))
        val createdTrend = createResponse.trend!!

        assertThat(createdTrend.quotes).isEmpty()
        assertThat(createdTrend.stats).isEmpty()
        assertThat(createdTrend.images).isEmpty()
        assertThat(createdTrend.products).isEmpty()
    }

    @Test
    fun `updateTrend preserves order of child entities`() {
        val originalTrend = Trend(
            title = "Original Trend",
            description = "Original description",
            isActive = true,
        )
        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = originalTrend))
        val createdTrend = createResponse.trend!!
        val trendToken = createdTrend.token!!.toToken<TREND>()

        val updateWithOrderedChildren = Trend(
            title = "Updated Trend",
            description = "Updated description",
            isActive = true,
            quotes = listOf(
                TrendQuote(title = "Quote A", description = "First quote"),
                TrendQuote(title = "Quote B", description = "Second quote"),
                TrendQuote(title = "Quote C", description = "Third quote"),
            ),
            stats = listOf(
                TrendStat(bigNumber = "100%", direction = TrendStat.Direction.UP, description = "Stat 1"),
                TrendStat(bigNumber = "50%", direction = TrendStat.Direction.DOWN, description = "Stat 2"),
            ),
        )

        val updateResponse = adminUserTester.updateTrend(trendToken, CreateOrUpdateTrendRequest(trend = updateWithOrderedChildren))
        val updatedTrend = updateResponse.trend!!

        assertThat(updatedTrend.quotes).hasSize(3)
        assertThat(updatedTrend.quotes[0].title).isEqualTo("Quote A")
        assertThat(updatedTrend.quotes[1].title).isEqualTo("Quote B")
        assertThat(updatedTrend.quotes[2].title).isEqualTo("Quote C")

        assertThat(updatedTrend.stats).hasSize(2)
        assertThat(updatedTrend.stats[0].bigNumber).isEqualTo("100%")
        assertThat(updatedTrend.stats[0].direction).isEqualTo(TrendStat.Direction.UP)
        assertThat(updatedTrend.stats[1].bigNumber).isEqualTo("50%")
        assertThat(updatedTrend.stats[1].direction).isEqualTo(TrendStat.Direction.DOWN)
    }

    @Test
    fun `createTrend with null header image properties`() {
        val trendWithNullHeaderImage = Trend(
            title = "Trend Without Header Image",
            description = "Test description",
            isActive = true,
            headerImage = null,
        )

        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = trendWithNullHeaderImage))
        val createdTrend = createResponse.trend!!

        assertThat(createdTrend.headerImage).isNull()
    }

    @Test
    fun `updateTrend clears existing child entities when updated with empty lists`() {
        val trendWithChildren = createSampleTrend()
        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = trendWithChildren))
        val createdTrend = createResponse.trend!!
        val trendToken = createdTrend.token!!.toToken<TREND>()

        val updateWithEmptyChildren = Trend(
            title = "Updated Trend",
            description = "Updated description",
            isActive = true,
            quotes = listOf(),
            stats = listOf(),
            images = listOf(),
            products = listOf(),
        )

        val updatedTrend = adminUserTester.updateTrend(trendToken, CreateOrUpdateTrendRequest(trend = updateWithEmptyChildren)).trend!!

        assertThat(updatedTrend.quotes).isEmpty()
        assertThat(updatedTrend.stats).isEmpty()
        assertThat(updatedTrend.images).isEmpty()
        assertThat(updatedTrend.products).isEmpty()
    }

    @Test
    fun `deleteTrend will delete trend`() {
        val trendWithChildren = createSampleTrend()
        val createResponse = adminUserTester.createTrend(CreateOrUpdateTrendRequest(trend = trendWithChildren))
        val trendToken = createResponse.trend!!.token!!.toToken<TREND>()

        assertThat(adminUserTester.getTrend(trendToken).trend!!.title).isEqualTo("API Test Trend")

        val deleteResponse = adminUserTester.deleteTrend(trendToken)

        assertThat(deleteResponse.isSuccess).isTrue()
        assertThat(adminUserTester.getTrend(trendToken).trend).isNull()
    }

    private fun createSampleTrend(): Trend {
        return Trend(
            title = "API Test Trend",
            description = "Description via API",
            headerImage = Image(
                url = "https://example.com/api-header.jpg",
                width = 800L,
                height = 400L,
            ),
            imageCaption = "API test caption",
            isActive = true,
            quotes = listOf(
                TrendQuote(
                    title = "First Quote",
                    description = "This is the first quote from API test",
                ),
                TrendQuote(
                    title = "Second Quote",
                    description = "This is the second quote from API test",
                ),
            ),
            stats = listOf(
                TrendStat(
                    bigNumber = "100%",
                    direction = TrendStat.Direction.UP,
                    description = "Perfect score",
                ),
                TrendStat(
                    bigNumber = "50x",
                    direction = TrendStat.Direction.UP,
                    description = "Growth multiplier",
                ),
            ),
            images = listOf(
                TrendImage(
                    url = "https://example.com/img1.jpg",
                    caption = "First API image",
                ),
                TrendImage(
                    url = "https://example.com/img2.jpg",
                    caption = "Second API image",
                ),
            ),
            products = listOf(),
        )
    }

    private fun createTrendWithAllData(trendToken: Token<TREND>, productToken: Token<PRODUCT>): Id<DbTrend> {
        return transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = trendToken,
                title = "Test Trend Title",
                description = "This is a detailed description of the test trend",
                headerImageUrl = "https://example.com/header.jpg",
                headerImageWidth = 1200L,
                headerImageHeight = 600L,
                imageCaption = "Header image showing the latest trend",
                descriptionTitle = "Description Section",
                descriptionBody = "This detailed body text explains the significance and impact of this emerging trend in the marketplace.",
                headlineDataTitle = "Key Data Points",
                headlineDataBody = "These statistics demonstrate the measurable impact and growth potential of this trend across various market segments.",
                statsSource = "Market Research Institute, Industry Analytics Report 2024",
                isActive = true,
                quotes = listOf(
                    TrendQuote(
                        title = "Expert Quote",
                        description = "This trend is absolutely revolutionary according to industry experts.",
                    ),
                    TrendQuote(
                        title = "Customer Testimonial",
                        description = "Our customers love this trend and have seen amazing results.",
                    ),
                ),
                stats = listOf(
                    TrendStat(
                        bigNumber = "85%",
                        direction = TrendStat.Direction.UP,
                        description = "Increase in customer satisfaction",
                    ),
                    TrendStat(
                        bigNumber = "2.5x",
                        direction = TrendStat.Direction.UP,
                        description = "Growth in market adoption",
                    ),
                ),
                images = listOf(
                    TrendImage(
                        url = "https://example.com/image1.jpg",
                        caption = "Primary trend visualization",
                    ),
                    TrendImage(
                        url = "https://example.com/image2.jpg",
                        caption = "Secondary supporting image",
                    ),
                ),
                products = listOf(
                    TrendProduct(
                        productToken = productToken.id,
                    ),
                ),
            )
        }
    }
}
