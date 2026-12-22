package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class ProductUniverseProductOptionPriceTestHelper @Inject internal constructor(
    private val factory: DbCatalogProductUniverseProductOptionPrice.Factory,
    private val transactor: Transactor,
    private val clock: Clock,
) {
    /**
     * Seeds suggested-price rows under [productToken] for the given [brandToken], all within a
     * single transaction.
     *
     * By default, generates [count] synthetic `PRODUCT_OPTION` tokens. API-level tests that need
     * the rows to round-trip through the wire cache as real products should pass real
     * [productToken] / [productOptionTokens] explicitly; when [productOptionTokens] is provided,
     * [count] is ignored and one row is seeded per entry.
     */
    fun createPricingIssueTokens(
        brandToken: Token<BRAND>,
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
        count: Int = 1,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionTokens: List<Token<PRODUCT_OPTION>>? = null,
        referenceMsrp: FaireMoney = FaireMoney(amountCents = 1000L, currency = "USD"),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        rankingScore: Double? = null,
        isEgregious: Boolean? = null,
        readyForActionsAt: DateTime? = null,
        sourceUrl: String? = null,
        sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship? = null,
        sourceProductOptionName: String? = null,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        val finalProductOptionTokens = productOptionTokens ?: List(count) { Token.generate() }
        return transactor.callPrimary { session ->
            finalProductOptionTokens.map { productOptionToken ->
                factory.create(
                    session = session,
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    brandToken = brandToken,
                    referenceMsrp = referenceMsrp,
                    source = source,
                    issueType = issueType,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = capturedAt,
                    status = status,
                    rankingScore = rankingScore,
                    isEgregious = isEgregious,
                    readyForActionsAt = readyForActionsAt,
                    sourceUrl = sourceUrl,
                    sellerRelationship = sellerRelationship,
                    sourceProductOptionName = sourceProductOptionName,
                ).token
            }
        }
    }

    /**
     * Sets [source] on the existing universe-price rows for [priceTokens] via
     * [DbCatalogProductUniverseProductOptionPrice.updateFieldsFromBackfill].
     */
    fun setSource(
        priceTokens: Collection<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        source: ProductUniverseProductOptionPriceSource,
    ) {
        transactor.callPrimary { session ->
            val prices = ProductUniverseProductOptionPriceQueries.findByTokens(session, priceTokens)
            for (dbPrice in prices) {
                dbPrice.updateFieldsFromBackfill(
                    session = session,
                    clock = clock,
                    source = source,
                )
            }
        }
    }

    companion object {
        const val FAKE_SOURCE_URL = "https://example.com/msrp-review-source"
        const val FAKE_SOURCE_PRODUCT_OPTION_NAME = "Source Site Option Name"
    }
}
