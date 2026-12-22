package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItemProductOption
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItemProductOptionSellerRelationshipEnum.SellerRelationship

/** Shared per-item builder used by review response assemblers. */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpReviewResponseItemBuilder {
    fun buildReviewItems(
        session: ReadSession,
        wireAdapter: WireAdapter,
        dbItems: List<DbMsrpReviewItem>,
        initialReviewerFullNameByToken: Map<Token<USER>, String?>,
        qaReviewerFullNameByToken: Map<Token<USER>, String?>,
        dbOptionsByItemToken: Map<Token<MSRP_REVIEW_ITEM>, List<DbMsrpReviewItemProductOption>>,
        productSummaryByToken: Map<Token<PRODUCT>, ProductQueries.ProductNameAndUnitMultiplier>,
        faireMsrpPriceByOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney?>,
        productUniversePricesByToken:
        Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, DbCatalogProductUniverseProductOptionPrice>,
    ): List<MsrpReviewItem> {
        return dbItems.map { dbItem ->
            val dbOptions = dbOptionsByItemToken[dbItem.token].orEmpty()
            val productToken = dbOptions.firstOrNull()?.productOption?.productToken
            val productOptions = dbOptions.map { dbOption ->
                buildOption(
                    session = session,
                    wireAdapter = wireAdapter,
                    dbOption = dbOption,
                    faireMsrpPriceByOptionToken = faireMsrpPriceByOptionToken,
                    productSummaryByToken = productSummaryByToken,
                    productUniversePricesByToken = productUniversePricesByToken,
                )
            }
            buildReviewItem(
                session = session,
                wireAdapter = wireAdapter,
                dbItem = dbItem,
                productToken = productToken,
                productName = productToken?.let { productSummaryByToken[it]?.productName },
                productOptions = productOptions,
                initialReviewerFullNameByToken = initialReviewerFullNameByToken,
                qaReviewerFullNameByToken = qaReviewerFullNameByToken,
            )
        }
    }

    private fun buildReviewItem(
        session: ReadSession,
        wireAdapter: WireAdapter,
        dbItem: DbMsrpReviewItem,
        productToken: Token<PRODUCT>?,
        productName: String?,
        productOptions: List<MsrpReviewItemProductOption>,
        initialReviewerFullNameByToken: Map<Token<USER>, String?>,
        qaReviewerFullNameByToken: Map<Token<USER>, String?>,
    ): MsrpReviewItem {
        return wireAdapter.toWire(dbItem).copy(
            productToken = productToken?.id,
            productName = productName,
            productOptions = productOptions,
            initialReviewerName = dbItem.initialReviewerToken?.let { initialReviewerFullNameByToken[it] },
            qaReviewerName = dbItem.qaReviewerToken?.let { qaReviewerFullNameByToken[it] },
        )
    }

    private fun buildOption(
        session: ReadSession,
        wireAdapter: WireAdapter,
        dbOption: DbMsrpReviewItemProductOption,
        faireMsrpPriceByOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney?>,
        productSummaryByToken: Map<Token<PRODUCT>, ProductQueries.ProductNameAndUnitMultiplier>,
        productUniversePricesByToken:
        Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, DbCatalogProductUniverseProductOptionPrice>,
    ): MsrpReviewItemProductOption {
        val productUniversePrice = productUniversePricesByToken[dbOption.productUniversePriceToken]
        return wireAdapter.toWire(dbOption).copy(
            faireMsrpPrice = faireMsrpPriceByOptionToken[dbOption.productOptionToken],
            faireCaseSize = productSummaryByToken[dbOption.productOption.productToken]?.unitMultiplier,
            sourceUrl = productUniversePrice?.sourceUrl,
            sellerRelationship = productUniversePrice?.sellerRelationship?.toProto(),
            sourceProductOptionName = productUniversePrice?.sourceProductOptionName,
            source = productUniversePrice?.source?.let(MispricingIssueSourceMappings::toMispricingIssueSource),
        )
    }
}

private fun ProductUniverseProductOptionPriceSellerRelationship.toProto(): SellerRelationship = when (this) {
    ProductUniverseProductOptionPriceSellerRelationship.BRAND_DIRECT -> SellerRelationship.BRAND_DIRECT
    ProductUniverseProductOptionPriceSellerRelationship.THIRD_PARTY_RESELLER ->
        SellerRelationship.THIRD_PARTY_RESELLER
    ProductUniverseProductOptionPriceSellerRelationship.UNCERTAIN -> SellerRelationship.UNCERTAIN
}
