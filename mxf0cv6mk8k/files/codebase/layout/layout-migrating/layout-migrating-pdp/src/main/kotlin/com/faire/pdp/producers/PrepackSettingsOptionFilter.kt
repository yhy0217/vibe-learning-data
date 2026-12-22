package com.faire.pdp.producers

import com.faire.common.mapNotNullToSet
import com.faire.product.prepacks.PrepackPurchasabilityResolver
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPrepackSettings

/**
 * Filters or overrides individual product options that belong only to prepacks that cannot sell (DRAFT, or
 * PUBLISHED but short on a size), based on the brand's [ProductPrepackSettings.enableOpenSizingForUnpublishedPrePacks]
 * toggle. With the toggle ON, the sold-out PUBLISHED prepacks' own fake options are removed too, so buyers see the
 * open-sized sizes instead of an out-of-stock prepack.
 *
 * Shared by the monolith and Layout `EnhancedProductProducer`s, so the prepack collections are passed in as
 * plain lists rather than as either service's own `PrepacksProducer.PrepacksData`. Only
 * [ProductCollection.items] and [com.faire.proto.data.ProductCollectionItem.productOptionToken] are read, both
 * of which Layout replicates, so the two callers see identical behaviour.
 *
 * [product] must already carry the fake prepack options from `PrePackUtils.enhanceProductWithFakeOptions`: a
 * PUBLISHED prepack counts as sellable unless its fake option is [Product.State.SALES_PAUSED].
 */
object PrepackSettingsOptionFilter {

    fun apply(
        product: Product,
        publishedPrepacks: List<ProductCollection>,
        draftPrepacks: List<ProductCollection>,
        productPrepackSettings: ProductPrepackSettings,
    ): Product {
        val plan = plan(product.options, publishedPrepacks, draftPrepacks, productPrepackSettings) ?: return product
        val productWithoutSoldOutPrepacks = excludeSoldOutPrepacks(product, plan.soldOutPrepacks, plan.sellablePrepacks)
        if (plan.unsellableOnlyOptionTokens.isEmpty()) return productWithoutSoldOutPrepacks

        return if (plan.shouldExclude) {
            excludeUnsellableOnlyOptions(productWithoutSoldOutPrepacks, plan.unsellableOnlyOptionTokens)
        } else {
            overrideSellingMethodForUnsellableOnlyOptions(productWithoutSoldOutPrepacks, plan.unsellableOnlyOptionTokens)
        }
    }

    /** The options [apply] keeps, for callers that have no [Product] and ignore its style groups. */
    fun applyToOptions(
        options: List<ProductOption>,
        publishedPrepacks: List<ProductCollection>,
        draftPrepacks: List<ProductCollection>,
        productPrepackSettings: ProductPrepackSettings,
    ): List<ProductOption> {
        val plan = plan(options, publishedPrepacks, draftPrepacks, productPrepackSettings) ?: return options
        val excludedOptionTokens = plan.soldOutPrepacks.mapNotNullToSet { it.token } +
            plan.unsellableOnlyOptionTokens.takeIf { plan.shouldExclude }.orEmpty()
        return options.filter { it.token !in excludedOptionTokens }
    }

    private fun plan(
        options: List<ProductOption>,
        publishedPrepacks: List<ProductCollection>,
        draftPrepacks: List<ProductCollection>,
        productPrepackSettings: ProductPrepackSettings,
    ): Plan? {
        val pausedPrepackTokens = options
            .filter { it.state == Product.State.SALES_PAUSED }
            .mapNotNullToSet { it.token }
        val (sellablePrepacks, unsellablePrepacks) = publishedPrepacks.partition { it.token !in pausedPrepackTokens }
        if (draftPrepacks.isEmpty() && unsellablePrepacks.isEmpty()) return null

        val shouldExclude = PrepackPurchasabilityResolver.shouldExcludeUnsellableOnlyOptions(
            productPrepackSettings.enableOpenSizingForUnpublishedPrePacks,
        )
        val sellableOptionTokens = sellablePrepacks
            .flatMap { it.items }.mapNotNullToSet { it.productOptionToken }
        val prepackOptionTokens = (publishedPrepacks + draftPrepacks)
            .flatMap { it.items }.mapNotNullToSet { it.productOptionToken }
        return Plan(
            sellablePrepacks = sellablePrepacks,
            soldOutPrepacks = if (shouldExclude) listOf() else unsellablePrepacks,
            unsellableOnlyOptionTokens = PrepackPurchasabilityResolver.computeUnsellableOnlyOptionTokens(
                sellableOptionTokens = sellableOptionTokens,
                prepackOptionTokens = prepackOptionTokens,
            ),
            shouldExclude = shouldExclude,
        )
    }

    /**
     * Toggle ON: drop the fake options of sold-out PUBLISHED prepacks, since their sizes are sold through open sizing
     */
    private fun excludeSoldOutPrepacks(
        product: Product,
        soldOutPrepacks: List<ProductCollection>,
        sellablePrepacks: List<ProductCollection>,
    ): Product {
        if (soldOutPrepacks.isEmpty()) return product

        val soldOutPrepackTokens = soldOutPrepacks.mapNotNullToSet { it.token }
        val productWithoutSoldOutPrepacks = excludeUnsellableOnlyOptions(product, soldOutPrepackTokens)
        val remainingOptionTokens = productWithoutSoldOutPrepacks.options.mapNotNullToSet { it.token }
        return productWithoutSoldOutPrepacks.copy(
            hasPrePacksAvailable = sellablePrepacks.any { it.token in remainingOptionTokens },
        )
    }

    /**
     * Toggle ON: keep unsellable-only options visible but override their style group's selling method
     * to PER_STYLE_MOQ (open sizing)
     */
    private fun overrideSellingMethodForUnsellableOnlyOptions(
        product: Product,
        unsellableOnlyOptionTokens: Set<String>,
    ): Product {
        return product.copy(
            styleGroups = product.styleGroups.mapValues { (_, group) ->
                if (group.optionTokens.any { it in unsellableOnlyOptionTokens }) {
                    group.copy(sellingMethod = Product.SellingMethod.PER_STYLE_MOQ)
                } else {
                    group
                }
            },
        )
    }

    /**
     * Toggle OFF: remove unsellable-only options from the product so they are not available for purchase
     */
    private fun excludeUnsellableOnlyOptions(
        product: Product,
        unsellableOnlyOptionTokens: Set<String>,
    ): Product {
        return product.copy(
            options = product.options.filter { it.token !in unsellableOnlyOptionTokens },
            styleGroups = product.styleGroups.mapValues { (_, optionTokenList) ->
                optionTokenList.copy(
                    optionTokens = optionTokenList.optionTokens.filter { it !in unsellableOnlyOptionTokens },
                )
            },
        )
    }

    private data class Plan(
        val sellablePrepacks: List<ProductCollection>,
        val soldOutPrepacks: List<ProductCollection>,
        val unsellableOnlyOptionTokens: Set<String>,
        val shouldExclude: Boolean,
    )
}
