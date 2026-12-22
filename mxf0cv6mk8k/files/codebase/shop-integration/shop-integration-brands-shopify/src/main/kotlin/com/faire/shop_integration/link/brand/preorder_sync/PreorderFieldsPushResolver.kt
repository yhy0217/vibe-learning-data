package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.Id
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolution
import com.faire.shop_integration.link.brand.preorder_sync.date.ShopifyPreorderDateResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * [alreadyPreorderOptionTokens] are the options left alone because Faire already has them as preorders.
 */
internal sealed interface PreorderFieldsPushDecision {
    val alreadyPreorderOptionTokens: Set<Token<PRODUCT_OPTION>>

    data class Update(
        val optionFieldsByOptionToken: Map<Token<PRODUCT_OPTION>, PreorderOptionFields>,
        override val alreadyPreorderOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ) : PreorderFieldsPushDecision

    data class Skip(
        val reason: String,
        override val alreadyPreorderOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ) : PreorderFieldsPushDecision
}

/**
 * Decides which preorder options of a Faire product get preorder fields pushed, and which fields.
 *
 * Each option gets the dates read from its Shopify product, replacing any it already has on Faire. Without a usable
 * Shopify date, an option that is already a preorder on Faire keeps its fields there, and any other option gets the
 * brand's missing ship window fallback. The product's lifecycle state is never changed, and catalogs rejects a
 * preorder with no ship date on any product that is not a draft, so an option of a published or unpublished product
 * that would get no ship date stays as it is on Faire.
 *
 * Every option to push must come back with its orderability type; without it an existing preorder
 * can't be told apart from an option that is available to ship, so the resolver throws instead of guessing.
 */
@Singleton
internal class PreorderFieldsPushResolver @Inject constructor(
    private val dateResolver: ShopifyPreorderDateResolver,
) {
    /**
     * @param posProductOptionIdsByOptionToken the Faire options to push preorder fields to, with the Shopify option
     *   each was classified from.
     */
    fun resolve(
        brandToken: Token<BRAND>,
        product: InternalProduct,
        posProductOptionIdsByOptionToken: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>>,
        signalFields: ProductPreorderSignalFields,
        preorderDateSettings: PreorderDateSettings,
        brandLocale: BrandLocale,
    ): PreorderFieldsPushDecision {
        if (product.lifecycleState == Product.LifecycleState.SOFT_DELETED) {
            return PreorderFieldsPushDecision.Skip("The Faire product is deleted", alreadyPreorderOptionTokens = setOf())
        }
        val liveOptionsByPosProductOptionId = product.options
            .filter { option -> option.lifecycleState != Product.LifecycleState.SOFT_DELETED }
            .mapNotNull { option ->
                posProductOptionIdsByOptionToken[option.token!!.toToken()]?.let { posProductOptionId ->
                    checkNotNull(option.orderabilityType) {
                        "Faire option ${option.token} of product ${product.token} has no orderability type"
                    }
                    posProductOptionId to option
                }
            }
            .toMap()
        if (liveOptionsByPosProductOptionId.isEmpty()) {
            return PreorderFieldsPushDecision.Skip(
                reason = "Every option that became a preorder is deleted on Faire",
                alreadyPreorderOptionTokens = setOf(),
            )
        }
        val needsShipDate = product.lifecycleState != Product.LifecycleState.DRAFT
        val resolutions = dateResolver.resolve(
            PreorderDateResolverInputBuilder.buildFromExistingProductOptions(
                signalFields = signalFields,
                faireOptionsByPosProductOptionId = liveOptionsByPosProductOptionId,
                preorderDateSettings = preorderDateSettings,
                brandLocale = brandLocale,
            ),
        )
        PreorderDateResolutionLogger.logEach(
            resolutions = resolutions,
            brandToken = brandToken,
            productDetails = mapOf("faireProductToken" to product.token.orEmpty()),
        )
        val alreadyPreorderOptionTokens = resolutions
            .filterIsInstance<PreorderDateResolution.KeepFairePreorderDates>()
            .mapToSet { resolution ->
                liveOptionsByPosProductOptionId.getValue(resolution.posProductOptionId).token!!.toToken<PRODUCT_OPTION>()
            }
        val optionFieldsByOptionToken = resolutions
            .mapNotNull { resolution ->
                PreorderOptionFields.fromPreorderDateResolution(resolution)
                    ?.takeIf { optionFields -> !needsShipDate || optionFields.expectedShipDate != null }
                    ?.let { optionFields ->
                        val faireOption = liveOptionsByPosProductOptionId.getValue(resolution.posProductOptionId)
                        faireOption.token!!.toToken<PRODUCT_OPTION>() to optionFields
                    }
            }
            .toMap()
        if (optionFieldsByOptionToken.isEmpty()) {
            return PreorderFieldsPushDecision.Skip(
                reason = "Nothing to update: each option is already a preorder on Faire, or has no ship date on a " +
                    "product that is not a draft",
                alreadyPreorderOptionTokens = alreadyPreorderOptionTokens,
            )
        }
        return PreorderFieldsPushDecision.Update(optionFieldsByOptionToken, alreadyPreorderOptionTokens)
    }
}
