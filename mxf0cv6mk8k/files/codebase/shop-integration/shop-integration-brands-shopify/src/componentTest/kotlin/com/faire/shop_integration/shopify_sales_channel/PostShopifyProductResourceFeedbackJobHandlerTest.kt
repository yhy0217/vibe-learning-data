package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.FeedbackState
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.Labels
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.ResourceAge
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.RESOURCE_FEEDBACK_SUCCESS_STATE
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import javax.ws.rs.core.Response

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class PostShopifyProductResourceFeedbackJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: PostShopifyProductResourceFeedbackJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var dbPosLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var validationResultsFactory: DbShopifyPosProductValidationResults.Factory

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var dbPosProductId: Id<DbPosProduct>
    private lateinit var externalProductId: String

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        seedPosLinkAndProduct()
        RecordedMetrics.clear()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `does not log a warning when Shopify returns a 404 for product resource feedback`() {
        shopifyClient.failOnCreateProductResourceFeedback = true
        shopifyClient.failureHttpCode = Response.Status.NOT_FOUND.statusCode
        shopifyClient.failureReason = ApiFailureReason.NOT_FOUND

        handleJob()

        assertThat(TestWarningAppender.takeLastMessageContaining(RESOURCE_FEEDBACK_WARNING_MESSAGE)).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `logs a warning when Shopify returns a non-404 failure for product resource feedback`() {
        shopifyClient.failOnCreateProductResourceFeedback = true
        shopifyClient.failureHttpCode = Response.Status.NOT_ACCEPTABLE.statusCode
        shopifyClient.failureReason = ApiFailureReason.BUSINESS_LOGIC_OTHER

        handleJob()

        assertThat(TestWarningAppender.takeLastMessageContaining(RESOURCE_FEEDBACK_WARNING_MESSAGE)).isNotNull()
    }

    @Test
    fun `posts a success state when no generator reports a feedback message`() {
        handleJob()

        val feedback = shopifyClient.getProductResourceFeedback(externalProductId)!!
        assertThat(feedback.state).isEqualTo(RESOURCE_FEEDBACK_SUCCESS_STATE)
        assertThat(feedback.messages).isEmpty()
    }

    @Test
    fun `counts a success post against the freshest resource age bucket`() {
        handleJob()

        assertPostCountIs(1, FeedbackState.SUCCESS, ResourceAge.UNDER_TEN_MINUTES)
    }

    @Test
    fun `counts a requires action post`() {
        transactor.callPrimary { session ->
            val dbValidationResults =
                ShopifyPosProductValidationResultsQueries.findByPosProductId(session, dbPosProductId)!!
            dbValidationResults.productImageMissing = true
            session.update(dbValidationResults)
        }

        handleJob()

        assertPostCountIs(1, FeedbackState.REQUIRES_ACTION, ResourceAge.UNDER_TEN_MINUTES)
    }

    @Test
    fun `buckets the resource age by how long ago the Shopify product was updated`() {
        clock.advance(2, TimeUnit.DAYS)
        handleJob()
        assertPostCountIs(1, FeedbackState.SUCCESS, ResourceAge.ONE_DAY_TO_SEVEN_DAYS)

        clock.advance(6, TimeUnit.DAYS)
        handleJob()
        assertPostCountIs(1, FeedbackState.SUCCESS, ResourceAge.OVER_SEVEN_DAYS)
    }

    @Test
    fun `counts a post whose Shopify call failed`() {
        shopifyClient.failOnCreateProductResourceFeedback = true
        shopifyClient.failureHttpCode = Response.Status.NOT_FOUND.statusCode

        handleJob()

        assertPostCountIs(1, FeedbackState.SUCCESS, ResourceAge.UNDER_TEN_MINUTES)
    }

    private fun handleJob() {
        handler.handle(PostShopifyProductResourceFeedbackJob(identifierToken = posLinkToken, dbPosProductId = dbPosProductId))
    }

    private fun assertPostCountIs(count: Int, feedbackState: FeedbackState, resourceAge: ResourceAge) {
        assertThatMetric(ShopifyProductResourceFeedbackPostedMetric)
            .withLabels(
                Labels.FEEDBACK_STATE withValue feedbackState,
                Labels.RESOURCE_AGE withValue resourceAge.label,
            )
            .hasCountOf(count)
    }

    private fun seedPosLinkAndProduct() {
        val brandToken: Token<BRAND> = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken, shopCurrency = CurrencyUnit.EUR)

        transactor.callPrimary { session ->
            val dbPosLink = dbPosLinkFactory.create(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-1",
                    accessToken = "test-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            posLinkToken = dbPosLink.token

            // FakeShopifyClient parses the product ID as a Shopify numeric product ID.
            externalProductId = "123"
            val dbPosProduct = DbPosProduct(dbPosLink, externalProductId).apply {
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)
            dbPosProductId = dbPosProduct.id

            validationResultsFactory.create(
                session = session,
                dbPosProduct = dbPosProduct,
                productImageMissing = false,
                productOptionPricesMissing = false,
                productOptionsHaveNonPositivePrices = false,
                productOptionPricesMismatchBrandCurrency = false,
                productHasMoreThanThreeOptions = false,
                productHasMoreThanMaxSupportedVariants = false,
            )
        }
    }
}

private const val RESOURCE_FEEDBACK_WARNING_MESSAGE = "While calling POST /products/resource_feedback"
