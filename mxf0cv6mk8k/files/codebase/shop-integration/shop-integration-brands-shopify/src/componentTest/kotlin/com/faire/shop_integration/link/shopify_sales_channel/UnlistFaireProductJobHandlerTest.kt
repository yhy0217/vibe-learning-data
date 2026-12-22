package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.shopify_sales_channel.UnlistFaireProductJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.UnlistFaireProductJob
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class UnlistFaireProductJobHandlerTest {
    // Use mockk for catalogs client to simulate API failures for error-handling tests
    private val catalogsServiceClient = mockk<CatalogsServiceClient>(relaxed = true)

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                AmazonSqsQueueConfig.Companion
                    .builder<UnlistFaireProductJob>()
                    .queueName("unlist-faire-product-job")
                    .handlerClass<UnlistFaireProductJobHandler>()
                    .defaultConsumerCount(15)
                    .buildModule(),
            )
            bind<CatalogsServiceClient>().toInstance(catalogsServiceClient)
        }
    }

    @Inject
    private lateinit var unlistFaireProductJobHandler: UnlistFaireProductJobHandler

    private val productToken: Token<PRODUCT> = "p_123".toToken()

    @Test
    fun `should skip job if Faire product is already deleted`() {
        val exception = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/internal/products/unpublish/",
                message = "Cannot make a SOFT_DELETED product UNPUBLISHED",
                reason = ApiFailureReason.BAD_REQUEST,
            ),
        )

        every {
            catalogsServiceClient.internalUnpublishProduct(match { it.productToken == productToken.id })
        } throws exception

        val jobRun = unlistFaireProductJobHandler.handle(UnlistFaireProductJob(identifierToken = productToken))
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product ${productToken.id} is deleted on Faire")
    }

    @Test
    fun `should skip job if Faire product is the last one from a collection`() {
        val exception = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/internal/products/unpublish/",
                message = "Product is in the published collections: Valentines Collection 2024. " +
                    "Please remove the product from the collections before un-publishing.",
                reason = ApiFailureReason.BAD_REQUEST,
            ),
        )

        every {
            catalogsServiceClient.internalUnpublishProduct(match { it.productToken == productToken.id })
        } throws exception

        val jobRun = unlistFaireProductJobHandler.handle(UnlistFaireProductJob(identifierToken = productToken))
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains(
            "we do not unpublish a product on Faire if it is the last product of a Faire Product Collection",
        )
    }
}
