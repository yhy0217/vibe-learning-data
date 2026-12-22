package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.HtmlCleaner

/**
 * Decides, per Shopify variant, whether it is a preorder and which of the brand's signal sources matched it.
 *
 * Only the sources in [PreorderClassificationInput.keywordsBySignalSource] are checked. Title, description and theme
 * template match when a keyword appears in the text, and tags match when a whole tag equals a keyword, all through
 * [PreorderKeywordMatcher]. The description's HTML is stripped before matching. Product-level matches apply to every
 * variant; a variant's own option values add the title source for that variant only. `PREORDER_APP` matches a
 * variant that has a preorder selling plan, and `OTHER` never matches.
 */
internal object ShopifyPreorderVariantClassifier {
    /**
     * Returns one classification per variant in [input], in the same order, with every matched signal source.
     */
    fun classify(input: PreorderClassificationInput): List<VariantPreorderClassification> {
        val productMatchedSignalSources = input.keywordsBySignalSource
            .filter { (source, keywords) -> matchesProduct(source, keywords, input.signalFields) }
            .keys
        val titleKeywords = input.keywordsBySignalSource[PreorderSignalSource.TITLE]
        val preorderAppSourceSelected = PreorderSignalSource.PREORDER_APP in input.keywordsBySignalSource
        return input.signalFields.variants.map { variant ->
            VariantPreorderClassification(
                posProductOptionId = variant.posProductOptionId,
                matchedSignalSources = productMatchedSignalSources +
                    variantMatchedSignalSources(variant, titleKeywords, preorderAppSourceSelected),
            )
        }
    }

    private fun variantMatchedSignalSources(
        variant: VariantPreorderSignalFields,
        titleKeywords: PreorderKeywords?,
        preorderAppSourceSelected: Boolean,
    ): Set<PreorderSignalSource> {
        return buildSet {
            if (optionValuesMatchTitleKeywords(variant, titleKeywords)) {
                add(PreorderSignalSource.TITLE)
            }
            if (preorderAppSourceSelected && variant.preorderSellingPlans.isNotEmpty()) {
                add(PreorderSignalSource.PREORDER_APP)
            }
        }
    }

    private fun matchesProduct(
        source: PreorderSignalSource,
        keywords: PreorderKeywords,
        product: ProductPreorderSignalFields,
    ): Boolean {
        return when (source) {
            PreorderSignalSource.TITLE -> matchesText(product.title, keywords)
            PreorderSignalSource.DESCRIPTION ->
                matchesText(HtmlCleaner.htmlToUnformattedText(product.descriptionHtml), keywords)
            PreorderSignalSource.TAGS -> product.tags.any { PreorderKeywordMatcher.equalsAny(it, keywords) }
            PreorderSignalSource.THEME_TEMPLATE -> matchesText(product.templateSuffix, keywords)
            PreorderSignalSource.PREORDER_APP,
            PreorderSignalSource.OTHER,
            -> false
        }
    }

    private fun optionValuesMatchTitleKeywords(
        variant: VariantPreorderSignalFields,
        titleKeywords: PreorderKeywords?,
    ): Boolean {
        return titleKeywords != null &&
            variant.optionValues.any { PreorderKeywordMatcher.matchesAny(it, titleKeywords) }
    }

    private fun matchesText(text: String?, keywords: PreorderKeywords): Boolean {
        return text != null && PreorderKeywordMatcher.matchesAny(text, keywords)
    }
}
