package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceFetcher

internal class FakeGoodMarginFlagExcludedOptionsStore : GoodMarginFlagExcludedOptionsStore {
    val exclusions = mutableMapOf<Token<PRODUCT_OPTION>, Boolean>()

    override fun isExcluded(optionToken: Token<PRODUCT_OPTION>): Boolean? = exclusions[optionToken]
}

internal class FakeGoodMarginFlagCategoryMedianStore : GoodMarginFlagCategoryMedianStore {
    val medians = mutableMapOf<Pair<String, GoodMarginFlagMarket>, GoodMarginFlagCategoryMedian>()

    override fun get(categoryPath: String, market: GoodMarginFlagMarket): GoodMarginFlagCategoryMedian? =
        medians[categoryPath to market]
}

internal class FakeVerifiedExternalPriceFetcher : VerifiedExternalPriceFetcher {
    val verifiedExternalPrices = mutableMapOf<Token<PRODUCT_OPTION>, List<VerifiedExternalPrice>>()

    override fun fetch(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<VerifiedExternalPrice>> = verifiedExternalPrices.filterKeys { it in productOptionTokens }
}

internal class FakeGoodMarginFlagCategoryNames : GoodMarginFlagCategoryNames {
    val names = mutableMapOf<String, String>()

    override fun localizedName(categoryPath: String): String? = names[categoryPath]
}
