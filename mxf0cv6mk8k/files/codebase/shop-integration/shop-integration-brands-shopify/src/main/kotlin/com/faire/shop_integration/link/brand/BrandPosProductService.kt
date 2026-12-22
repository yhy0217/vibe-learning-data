package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.GetBrandMatchedPosProductOptionDetailsResponse
import com.faire.shop_integration.GetBrandMatchedPosProductOptionPriceCurrenciesResponse
import com.faire.shop_integration.GetPosProductCountSummaryResponse
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.ShopifyBannerDismissalQueries
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportService.Companion.SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.persistence.ShopIntegrationDatabase
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.google.inject.Provider
import jakarta.inject.Inject

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandPosProductService @Inject internal constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val shopIntegrationDatabaseProvider: Provider<ShopIntegrationDatabase>,
) {
    fun getProductsMissingRequiredInfoByBannerType(bannerType: ShopifySalesChannelBannerType): List<String> {
        return transactor.callReplicaReadOnly { session ->
            val latestDismissedAt = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = linkScoping.brandLinkId,
                bannerType = bannerType,
            )?.dismissedAt

            ShopifyPosProductValidationResultsQueries.findExternalIdsWithoutRequiredInfoByPosLinkId(
                session = session,
                posLinkId = linkScoping.posLinkId,
                updatedAfter = latestDismissedAt?.toDateTime(),
                excludingStatuses = SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
            )
        }
    }

    fun getCountSummary(): GetPosProductCountSummaryResponse {
        return transactor.callReplicaReadOnly { session ->
            val availableProductsCount = PosProductQueries.countAvailableProducts(session, linkScoping.posLinkId)

            val missingRequiredInfoProductCount = ShopifyPosProductValidationResultsQueries.countProductsWithoutRequiredInfoByPosLinkId(
                session = session,
                posLinkId = linkScoping.posLinkId,
                updatedAfter = null,
                excludingStatuses = SHOPIFY_PRODUCT_STATUSES_TO_EXCLUDE,
            )

            // This includes matches with invalid products. We cannot import those, but brands can manually match them
            val matchedPosProductAndOptionIds = BrandProductOptionMatchQueries.findMatchedPosProductOptionIdAndPosProductId(
                session,
                linkScoping.brandLinkId,
            )
            val posProductOptionLinkedExternalIds = matchedPosProductAndOptionIds.mapToSet { it.posProductOptionExternalId }
            val posProductOptionLinkedCount = posProductOptionLinkedExternalIds.size.toLong()
            val posProductLinkedCount = matchedPosProductAndOptionIds.mapToSet { it.posProductId }.size.toLong()

            val posProductOptionUnlinkedCount = shopIntegrationDatabaseProvider.get()
                .posProductQueries
                .findProductsToImportTotalCount(posLinkId = linkScoping.posLinkId.id, includeInvalid = false)
                .executeAsOne()
                .totalProductOptions

            GetPosProductCountSummaryResponse(
                missingRequiredInfoProductCount = missingRequiredInfoProductCount,
                posProductOptionLinkedCount = posProductOptionLinkedCount,
                posProductOptionUnlinkedCount = posProductOptionUnlinkedCount,
                posProductLinkedCount = posProductLinkedCount,
                posProductAvailableCount = availableProductsCount,
            )
        }
    }

    fun getProductOptionTokenToMatchedCurrencies(
        brandLinkId: Id<DbBrandLink>,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, GetBrandMatchedPosProductOptionPriceCurrenciesResponse.Currencies> {
        return transactor.callReplicaReadOnly { session ->
            val productOptionTokenToCurrencies = BrandProductOptionMatchQueries.findCurrenciesByProductOptionTokens(
                session = session,
                brandLinkId = brandLinkId,
                productOptionTokens = productOptionTokens,
            )

            productOptionTokenToCurrencies.mapValues { entry ->
                GetBrandMatchedPosProductOptionPriceCurrenciesResponse.Currencies(
                    currencies = entry.value,
                )
            }
        }
    }

    fun getBrandMatchedPosProductOptionDetails(
        brandLinkId: Id<DbBrandLink>,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): GetBrandMatchedPosProductOptionDetailsResponse {
        return transactor.callReplicaReadOnly { session ->
            val matchedProductOptionsWithCurrencies =
                BrandProductOptionMatchQueries.findMatchedProductOptionsWithCurrenciesByProductOptionTokens(
                    session = session,
                    brandLinkId = brandLinkId,
                    productOptionTokens = productOptionTokens,
                )

            GetBrandMatchedPosProductOptionDetailsResponse(
                matchedPosProductOptions = matchedProductOptionsWithCurrencies
                    .mapKeys { it.key.id }
                    .mapValues { (_, data) ->
                        GetBrandMatchedPosProductOptionDetailsResponse.MatchedPosProductOptionDetails(
                            posProductExternalId = data.posProductExternalId,
                            currencies = data.currencies,
                        )
                    },
            )
        }
    }
}
