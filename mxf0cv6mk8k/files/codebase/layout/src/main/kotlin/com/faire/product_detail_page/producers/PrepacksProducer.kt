package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.prepack.LayoutPrePackUtilsDataLoader
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val PREPACK_STATES = listOf(ProductCollection.State.PUBLISHED, ProductCollection.State.DRAFT)

/**
 * Layout port of the monolith's `com.faire.pdp.producers.PrepacksProducer`.
 *
 * The monolith reads `product_collections` through `ProductCollectionQueries`, which is not Layout-reachable, so this
 * reads the replicated `product_collections` / `product_collection_items` tables via [LayoutPrePackUtilsDataLoader]
 * and reassembles the protos with [PrepackCollectionAssembler] -- see that object for the field-level parity contract.
 */
@Singleton
internal class PrepacksProducer @Inject constructor(
    private val layoutPrePackUtilsDataLoader: LayoutPrePackUtilsDataLoader,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): PrepacksData {
        return batchFetchPrepacks(setOf(productToken), localeKeyProvider.get()).getValue(productToken)
    }

    /**
     * Every requested product is present in the result, with empty lists when it has no prepacks.
     */
    fun batchFetchPrepacks(
        productTokens: Set<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, PrepacksData> {
        val prepacksByProductToken = layoutPrePackUtilsDataLoader
            .getPrepackDataByProductTokensForStates(
                productTokens = productTokens,
                states = PREPACK_STATES,
                localeKey = localeKey,
            )
            .groupBy { it.itemProductToken }
            .mapValues { (_, prepackRows) -> PrepackCollectionAssembler.toProductCollections(prepackRows) }

        return productTokens.associateWith { productToken ->
            val (published, draft) = prepacksByProductToken[productToken].orEmpty()
                .partition { it.state == ProductCollection.State.PUBLISHED }
            PrepacksData(
                publishedPrepacks = published,
                draftPrepacks = draft,
            )
        }
    }

    data class PrepacksData(
        val publishedPrepacks: List<ProductCollection>,
        val draftPrepacks: List<ProductCollection>,
    )
}
