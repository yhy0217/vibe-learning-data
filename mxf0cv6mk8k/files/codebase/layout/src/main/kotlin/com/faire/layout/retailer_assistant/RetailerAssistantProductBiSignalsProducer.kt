package com.faire.layout.retailer_assistant

import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider
import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantVisiblePageProductsProducer.VisiblePageProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val PRODUCT_BI_SIGNALS_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Fetches trending and store-group bestseller signals for visible products directly from
 * [ProductBISignalsDynamoBackedDataProvider], skipping UI badge experiment gating so no setting
 * exposures are recorded. Runs as its own time-bounded node so a timeout or failure leaves
 * `RetailerAssistantProduct.Performance` trending and store-group fields unset without failing
 * the request.
 */
@Singleton
internal class RetailerAssistantProductBiSignalsProducer @Inject constructor(
    private val productBISignalsDynamoBackedDataProvider: ProductBISignalsDynamoBackedDataProvider,
) : Producer {
    override val timeout: Duration = PRODUCT_BI_SIGNALS_TIMEOUT

    @Produces
    fun produces(
        @VisiblePageProducts pageProductsByToken: Map<Token<PRODUCT>, RetailerAssistantPageProduct>,
    ): Map<Token<PRODUCT>, ProductBISignalsEntry> {
        if (pageProductsByToken.isEmpty()) return mapOf()

        return pageProductsByToken.keys
            .asSequence()
            .chunked(FaireDynamoDBClient.MAX_BATCH_OPERATION_LIMIT)
            .flatMap { chunk -> productBISignalsDynamoBackedDataProvider.get(chunk).entries }
            .associate { (token, entry) -> token to entry }
    }
}
