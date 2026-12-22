package com.faire.carts.producers

import com.faire.api.ApiException
import com.faire.api.requireRequest
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.prepacks.PrepackPurchasabilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data object CartUpdatePrepackRatiosVerified

@Singleton
internal class CartUpdatePrepackRatiosProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        productData: CartUpdateProductData,
        prepackData: CartUpdatePrepackData,
    ): CartUpdatePrepackRatiosVerified {
        if (context.isForBrandInvoice) return CartUpdatePrepackRatiosVerified

        val productOptionTokenToProductOptions = productData.productOptionTokenToProductOption
        val prePacks = prepackData.prepacks.filter { it.isPublished }
        val sellablePrePacks = prePacks.filter { it.isSellable }

        rejectUnsellableOnlyPrepackOptionsExcludedFromSale(
            cartItems = cartItemsToModify,
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
            prepackData = prepackData,
        )

        val prePackOptionTokens = sellablePrePacks
            .flatMap { it.activeItems }
            .mapToSet { it.productOptionToken }

        for (cartItem in cartItemsToModify) {
            if (cartItem.productOptionToken in prePackOptionTokens && cartItem.productCollectionToken == null) {
                requireRequest(cartItem.quantity == 0L) {
                    stringTranslator.get(
                        "cart.errors.product_option_prepack",
                        productOptionTokenToProductOptions.getValue(cartItem.productOptionToken).name.toString(),
                        cartItem.productOptionToken,
                    )
                }
            }
        }

        val prePackTokenToCartItems = cartItemsToModify
            .filter { it.productCollectionToken != null }
            .groupBy { it.productCollectionToken!! }

        for ((prePackToken, cartItemsForPrepack) in prePackTokenToCartItems) {
            val prePack = prePacks.firstOrNull { it.token == prePackToken }
            if (prePack == null) {
                if (cartItemsForPrepack.all { it.quantity == 0L }) continue
                throw ApiException.badRequest(
                    stringTranslator.get(
                        "cart.errors.invalid_collection_token",
                        prePackToken.id,
                        cartItemsForPrepack.joinToString(",") { it.productOptionToken.id },
                    ),
                )
            }

            if (!prePack.isSellable) {
                if (cartItemsForPrepack.all { it.quantity == 0L }) continue
                throw ApiException.badRequest(
                    stringTranslator.get(
                        "cart.errors.prepack_not_sellable",
                        prePack.description.orEmpty(),
                        prePackToken.id,
                    ),
                )
            }

            verifyPrePackMultipliers(prePack, cartItemsForPrepack)
        }

        return CartUpdatePrepackRatiosVerified
    }

    private fun verifyPrePackMultipliers(
        prePack: CartUpdatePrepack,
        cartItemsForPrepack: List<UpdateRequestCartItem>,
    ) {
        val multipliers = prePack.activeItems
            .filter { it.isProductOptionPublished }
            .map { prePackItem ->
                val expectedToken = prePackItem.productOptionToken
                val expectedQuantity = prePackItem.quantity
                val matchingItem = cartItemsForPrepack.firstOrNull { it.productOptionToken == expectedToken }
                    ?: throw ApiException.badRequest(
                        stringTranslator.get(
                            "cart.errors.missing_prepack",
                            expectedToken,
                            prePack.token,
                        ),
                    )

                if (matchingItem.quantity % expectedQuantity != 0L) {
                    throw ApiException.badRequest(
                        stringTranslator.get(
                            "cart.errors.quantity_not_multiple",
                            expectedToken,
                            matchingItem.quantity,
                            expectedQuantity,
                        ),
                    )
                }

                matchingItem.quantity / expectedQuantity
            }

        if (multipliers.distinct().count() > 1) {
            throw ApiException.badRequest(
                stringTranslator.get(
                    "cart.errors.prepack_size_ratios",
                    stringTranslator.concatenateListWithAnd(
                        cartItemsForPrepack.map { "${it.productOptionToken} = ${it.quantity}" },
                    ),
                ),
            )
        }
    }

    /**
     * Rejects adding (or increasing the quantity of) a product option that is in a PUBLISHED or DRAFT prepack but
     * in no sellable PUBLISHED prepack, when the option's brand has
     * [ProductPrepackSettings.enableOpenSizingForUnpublishedPrePacks][
     * com.faire.proto.data.ProductPrepackSettings.enableOpenSizingForUnpublishedPrePacks] set to `false`.
     *
     * Such an option is not in the sellable-prepack lookup above, which would otherwise treat it as an ordinary
     * non-prepack item and let it through unchecked. Mirrors the PDP's
     * [com.faire.pdp.producers.PrepackSettingsOptionFilter] via the shared [PrepackPurchasabilityResolver] rule.
     */
    private fun rejectUnsellableOnlyPrepackOptionsExcludedFromSale(
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        prepackData: CartUpdatePrepackData,
    ) {
        for (cartItem in prepackData.prepacks.addedUnsellableOnlyCartItems(cartItems)) {
            val productOption = productOptionTokenToProductOptions.getValue(cartItem.productOptionToken)
            val shouldExclude = PrepackPurchasabilityResolver.shouldExcludeUnsellableOnlyOptions(
                prepackData.enableOpenSizingForUnpublishedPrePacksByProductToken[productOption.productToken],
            )
            if (shouldExclude) {
                throw ApiException.badRequest(
                    stringTranslator.get(
                        "cart.errors.product_option_not_sellable",
                        productOption.name.toString(),
                        cartItem.productOptionToken,
                    ),
                )
            }
        }
    }
}
