package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.proto.data.product.pricing.MispricingIssueSource

internal object MispricingIssueSourceMappings {
    fun toProductUniverseProductOptionPriceSource(
        proto: MispricingIssueSource?,
    ): ProductUniverseProductOptionPriceSource = when (proto) {
        null,
        MispricingIssueSource.MISPRICING_ISSUE_SOURCE_UNKNOWN,
        MispricingIssueSource.BRAND_WEBSITE,
        -> ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
        MispricingIssueSource.SHOPIFY_INTEGRATION -> ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION
        MispricingIssueSource.AMAZON -> ProductUniverseProductOptionPriceSource.AMAZON
    }

    fun toMispricingIssueSource(
        db: ProductUniverseProductOptionPriceSource,
    ): MispricingIssueSource = when (db) {
        ProductUniverseProductOptionPriceSource.BRAND_WEBSITE -> MispricingIssueSource.BRAND_WEBSITE
        ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION -> MispricingIssueSource.SHOPIFY_INTEGRATION
        ProductUniverseProductOptionPriceSource.AMAZON -> MispricingIssueSource.AMAZON
    }
}
