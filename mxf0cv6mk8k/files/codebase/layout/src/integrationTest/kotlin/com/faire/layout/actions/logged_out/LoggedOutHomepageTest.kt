package com.faire.layout.actions.logged_out

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.FORWARDED_PATH_HEADER
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_LONDON_IP
import com.faire.geoip.FakeGeoIpProvider.Companion.TEST_NEW_YORK_IP
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.homepage.logged_out.TopSellingHomepageProductImageDynamoProvider
import com.faire.layout.homepage.logged_out.TopSellingProductImage
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTableFor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutHomepageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var topSellingHomepageProductImageDynamoProvider: TopSellingHomepageProductImageDynamoProvider

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        dynamoDBTableFactory.recreateTableFor(topSellingHomepageProductImageDynamoProvider)
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `returns empty layout when cache is cold`() {
        val response = anonymousUserTester.apiGetLoggedOutHomepage()

        assertThat(response.requestId).isNotBlank()
        assertThat(response.layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `global carousel excludes unpublished deleted and backordered products`() {
        val activeTokens = seedProducts("GLOBAL+home_living", includeBackordered = true)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val response = anonymousUserTester.withRequestInformationOverride(ipAddress = TEST_NEW_YORK_IP) {
            anonymousUserTester.apiGetLoggedOutHomepage()
        }

        assertCarousel(
            response.layoutElements.single(),
            OnClickEventNames.LOGGED_OUT_HOMEPAGE_GLOBAL_PRODUCTS_CAROUSEL,
            "Bestsellers you might like",
            activeTokens,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `geo carousel excludes unpublished and deleted products`() {
        val activeTokens = seedProducts("EU|GBR+home_living", includeBackordered = false)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val response = anonymousUserTester.withRequestInformationOverride(
            ipAddress = TEST_LONDON_IP,
            headers = mapOf(FORWARDED_PATH_HEADER to "/en-gb"),
        ) {
            anonymousUserTester.apiGetLoggedOutHomepage()
        }

        assertCarousel(
            response.layoutElements.single(),
            OnClickEventNames.LOGGED_OUT_HOMEPAGE_GEO_PRODUCTS_CAROUSEL,
            "Bestsellers near you",
            activeTokens,
        )
    }

    private fun seedProducts(geoCategoryKey: String, includeBackordered: Boolean): List<Token<PRODUCT>> {
        val brand = testSetupHelper.createBrand()
        val activeTokens = List(6) { testSetupHelper.createProductForBrand(brandToken = brand.token).token }
        val excludedTokens = buildList {
            add(
                testSetupHelper.createProductForBrand(
                    brandToken = brand.token,
                    lifecycleState = UNPUBLISHED,
                    state = NOT_FOR_SALE,
                ).token,
            )
            add(
                testSetupHelper.createProductForBrand(
                    brandToken = brand.token,
                    lifecycleState = SOFT_DELETED,
                    state = DELETED,
                ).token,
            )
            if (includeBackordered) {
                add(
                    testSetupHelper.createProductForBrand(
                        brandToken = brand.token,
                        state = SALES_PAUSED,
                        backorderedUntilDate = clock.currentDateTime().plusDays(7),
                    ).token,
                )
            }
        }

        val keyToImages = (excludedTokens + activeTokens).mapIndexed { index, token ->
            val key = geoCategoryKey to index
            val image = TopSellingProductImage(token.id, "https://example.com/image$index.jpg")
            key to image
        }

        dataProviderTester.insertIntoDynamo(
            dataProvider = topSellingHomepageProductImageDynamoProvider,
            keyToValue = keyToImages.toMap(),
        )

        return activeTokens
    }

    private fun assertCarousel(
        carousel: LayoutElement,
        clickEventName: String,
        title: String,
        expectedTokens: List<Token<PRODUCT>>,
    ) {
        with(carousel) {
            assertThat(mainText).isEqualTo(title)
            assertThat(type).isEqualTo(PRODUCT_TILE_CAROUSEL)
            assertThat(onClickEventName).isEqualTo(clickEventName)
            assertThat(layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(expectedTokens.map { it.id })
        }
    }
}
