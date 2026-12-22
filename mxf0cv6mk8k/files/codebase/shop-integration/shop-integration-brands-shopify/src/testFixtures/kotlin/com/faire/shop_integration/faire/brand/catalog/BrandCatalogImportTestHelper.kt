package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CANCELLED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.CREATED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.ENTITY_RESOLUTION
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.EXPIRED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.FAILED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PULLED_FROM_SHOPIFY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PULLING_FROM_SHOPIFY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.PUSHING_TO_FAIRE
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.RETRY
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.STARTED
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState.SUCCEEDED
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.persistence.DbApiFailure
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val dbApiFailureFactory: DbApiFailure.Factory,
) {
    fun advanceBrandCatalogImportTo(
        token: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        newState: BrandCatalogImport.BrandCatalogImportState,
        brandLinkId: Id<DbBrandLink>,
    ) {
        transactor.callPrimary { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, token).apply {
                if (newState == CANCELLED) {
                    markCancelled()
                    return@callPrimary
                }

                while (state != newState) {
                    when (state) {
                        CREATED -> markStarted()
                        STARTED -> markPullingFromShopify()
                        PULLING_FROM_SHOPIFY -> {
                            if (newState == SUCCEEDED) {
                                markPulledFromShopify()
                            } else {
                                markFailed(dbApiFailureFactory.create(ApiFailure(reason = ApiFailureReason.BUSINESS_LOGIC_OTHER)))
                            }
                        }
                        PULLED_FROM_SHOPIFY -> markPushingToFaire()
                        PUSHING_TO_FAIRE -> {
                            if (newState == SUCCEEDED) {
                                markSucceeded()
                            } else {
                                markFailed(dbApiFailureFactory.create(ApiFailure(reason = ApiFailureReason.BUSINESS_LOGIC_OTHER)))
                            }
                        }
                        SUCCEEDED, FAILED, CANCELLED, RETRY, EXPIRED, ENTITY_RESOLUTION -> {
                            throw IllegalStateException("can not be $state")
                        }
                    }
                }
            }

            session.save(dbImport)
        }
    }
}
