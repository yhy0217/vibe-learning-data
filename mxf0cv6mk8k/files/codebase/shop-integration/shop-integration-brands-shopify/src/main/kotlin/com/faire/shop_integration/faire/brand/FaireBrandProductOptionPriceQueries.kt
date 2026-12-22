package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.product.PriceRegion
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object FaireBrandProductOptionPriceQueries :
    EntityQueries<DbFaireBrandProductOptionPrice>(DbFaireBrandProductOptionPrice::class.java) {
    fun singleOrNullByFaireProductOptionTokenAndPriceRegion(
        session: ReadSession,
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        priceRegion: PriceRegion,
    ): DbFaireBrandProductOptionPrice? {
        return session.createYawnCriteria(DbFaireBrandProductOptionPriceTable) { prices ->
            addEq(prices.productOptionToken, faireProductOptionToken)
            addEq(prices.priceRegion, priceRegion)
        }
            .uniqueResult()
    }

    fun findByProductOptionTokensAndCurrencies(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        currencies: Collection<CurrencyUnit>,
    ): Map<Token<PRODUCT_OPTION>, List<DbFaireBrandProductOptionPrice>> {
        if (productOptionTokens.isEmpty() || currencies.isEmpty()) {
            return mapOf()
        }

        return session.createYawnCriteria(DbFaireBrandProductOptionPriceTable) { prices ->
            addIn(prices.productOptionToken, productOptionTokens)
            addIn(prices.currency, currencies)
            addEq(prices.deleted, false)
        }
            .list()
            .groupBy { it.productOptionToken }
    }
}
