package com.faire.carts.v2

import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric.Result.COLLABORATORS_ONLY
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric.Result.MATCH
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric.Result.MISMATCH
import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.carts.producers.CartUpdateResponseGraph
import com.faire.core.logging.LoggingMdc
import com.faire.producers.migrations.BaseProducerShadowReadComparator
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUpdateResponseShadowComparator @Inject constructor(
    private val cartFetcher: CartFetcher,
    private val cartUpdateResponseGraph: CartUpdateResponseGraph,
    private val settings: Settings,
) : BaseProducerShadowReadComparator<CartInformation>() {
    fun getCartInformation(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): CartInformation = execute(
        legacyAction = Action(
            name = CART_FETCHER_ACTION,
            action = {
                cartFetcher.getCartInformation(
                    retailer = cartRetailer,
                    validatedGetCartRequest = validatedGetCartRequest,
                    includeEmptyBrandCarts = true,
                )
            },
        ),
        producerAction = Action(
            name = RESPONSE_GRAPH_ACTION,
            action = {
                cartUpdateResponseGraph.produces(
                    cartRetailer = cartRetailer,
                    validatedGetCartRequest = validatedGetCartRequest,
                    includeEmptyBrandCarts = true,
                )
            },
        ),
    )

    override fun enableProducerAction(): Boolean = false

    override fun enableShadowReads(): Boolean =
        settings.get(LoggingMdc.rootOperationIdOrNew(), ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124)

    override fun diff(originalResult: CartInformation, shadowReadsResult: CartInformation): Sequence<DiffResult> {
        val diff = CartInformationFieldDiffer.diff(expected = originalResult, actual = shadowReadsResult)
        CartUpdateResponseShadowComparisonMetric.record(
            when {
                diff.mismatchedFields.isNotEmpty() -> MISMATCH
                diff.onlyCollaboratorsDiffer -> COLLABORATORS_ONLY
                else -> MATCH
            },
        )
        return diff.mismatchedFields.asSequence().map { field ->
            DiffResult(
                logMessage = "Cart update response shadow mismatch on $field",
                metadata = mismatchMetadata(originalResult, field, diff),
            )
        }
    }

    private fun mismatchMetadata(
        originalResult: CartInformation,
        field: String,
        diff: CartInformationDiff,
    ): Map<String, Any> {
        val metadata = mapOf("cartToken" to originalResult.cartToken.id, "field" to field)
        return if (field == BRAND_CARTS_FIELD) {
            metadata + (BRAND_CART_PATHS_METADATA_KEY to diff.mismatchedBrandCartPaths.joinToString(","))
        } else {
            metadata
        }
    }

    companion object {
        const val CART_FETCHER_ACTION = "CartUpdater.cartFetcher"
        const val RESPONSE_GRAPH_ACTION = "CartUpdater.cartUpdateResponseGraph"
        const val BRAND_CART_PATHS_METADATA_KEY = "brandCartPaths"
        private const val BRAND_CARTS_FIELD = "brandCartsV2"
    }
}
