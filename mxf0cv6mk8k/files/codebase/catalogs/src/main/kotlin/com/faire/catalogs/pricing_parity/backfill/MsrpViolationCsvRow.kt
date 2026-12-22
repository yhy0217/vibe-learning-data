package com.faire.catalogs.pricing_parity.backfill

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.FaireMoney
import org.joda.time.DateTime

/**
 * A parsed MSRP violation CSV row.
 *
 * Only the identifier fields ([productOptionToken], [canonicalCrawlToken]) are guaranteed to be
 * present, since they are the keys used to locate the row. All other fields are nullable: a
 * `MODIFY_EXISTING` backfill only needs to supply the fields it wants to change, while an
 * `APPEND_NEW` backfill must supply every required field (enforced when the new row is created).
 */
internal data class MsrpViolationCsvRow(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val canonicalCrawlToken: String,
    val productToken: Token<PRODUCT>?,
    val brandToken: Token<BRAND>?,
    val referenceMsrp: FaireMoney?,
    val source: ProductUniverseProductOptionPriceSource?,
    val pageOptionToken: String?,
    val capturedAt: DateTime?,
    val status: ProductUniverseProductOptionPriceStatus?,
    val rankingScore: Double?,
    val isEgregious: Boolean?,
    val sourceUrl: String?,
    val issueType: ProductUniverseProductOptionPriceIssueType?,
    val sourceProductOptionName: String?,
)
