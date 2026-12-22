package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.USER
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.PRODUCT_CHANGE_HISTORY
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.AccountUser
import com.faire.proto.data.FaireAutomatedUpdateSource
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType
import com.faire.proto.data.FaireUser
import com.faire.proto.data.Product.CreatedWith
import com.faire.proto.data.ProductChangeHistoryActor
import com.faire.proto.data.User
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(PRODUCT_CHANGE_HISTORY)

/**
 * Service for fetching and parsing product change history for a specific version into the API response.
 */
@Singleton
@TagProductArea(PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryActorBuilder @Inject constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
) {
    fun buildActor(entry: ProductChangeHistoryEntryData): ProductChangeHistoryActor? {
        return if (entry.changeUserToken != null) {
            buildUserActorOrFaireUserActor(entry.changeUserToken)
                ?: entry.changeApiPartnerToken?.let { buildApiPartnerActor(it) }
        } else if (entry.changeApiPartnerToken != null) {
            buildApiPartnerActor(entry.changeApiPartnerToken)
        } else if (entry.changeSource != null) {
            buildFaireAutomatedUpdateSourceActor(entry)
        } else {
            logger.error("No actor found for entry with version id: ${entry.versionId}")
            null
        }
    }

    private fun buildApiPartnerActor(apiPartnerToken: Token<API_PARTNER>): ProductChangeHistoryActor {
        return ProductChangeHistoryActor(
            apiPartnerReference = ProductChangeHistoryActor.ApiPartnerReference(
                token = apiPartnerToken.id,
            ),
        )
    }

    private fun buildUserActorOrFaireUserActor(userToken: Token<USER>): ProductChangeHistoryActor? {
        val userType = transactor.callPrimaryReadOnly { session ->
            UserQueries.findByTokenOrNull(session, userToken)?.type
        }

        return when (userType) {
            User.Type.ADMIN,
            User.Type.EDITOR,
            -> {
                // Faire employees
                ProductChangeHistoryActor(
                    faireUser = FaireUser(
                        type = FaireUser.UserType.ADMIN,
                    ),
                )
            }
            User.Type.BRAND_USER -> {
                ProductChangeHistoryActor(
                    user = AccountUser(
                        userToken = userToken.id,
                    ),
                )
            }
            User.Type.GUEST,
            User.Type.UNKNOWN,
            User.Type.USER,
            User.Type.STYLIST,
            User.Type.CONSUMER,
            User.Type.DEVELOPER,
            User.Type.AUDITOR,
            User.Type.POTENTIAL_SIGN_UP_LEAD,
            User.Type.SERVICE_ACCOUNT,
            User.Type.PENDING_BRAND_USER,
            User.Type.PENDING_RETAILER_USER,
            null,
            -> {
                logger.warn("Unexpected user type $userType for user token: ${userToken.id}")
                null
            }
        }
    }

    private fun buildFaireAutomatedUpdateSourceActor(
        entry: ProductChangeHistoryEntryData,
    ): ProductChangeHistoryActor? {
        return when (entry.changeSource) {
            CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.SHOPIFY,
                        displayName = stringTranslator.get("product_change_history.automated_update_source.shopify"),
                    ),
                )
            }
            CreatedWith.SHOPIFY_INTEGRATION_BACKFILL -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.SHOPIFY,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.shopify_integration_backfill",
                        ),
                    ),
                )
            }
            CreatedWith.BRAND_SHOP_CURRENCY_CHANGED -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.SHOP_CURRENCY_CHANGE,
                        displayName = stringTranslator.get("product_change_history.automated_update_source.shop_currency_change"),
                    ),
                )
            }
            CreatedWith.FULFILLED_BY_FAIRE -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.FULFILLED_BY_FAIRE,
                        displayName = stringTranslator.get("product_change_history.automated_update_source.fulfilled_by_faire"),
                    ),
                )
            }
            CreatedWith.WEB_BRIDGE_SINGLE_SCRAPE,
            CreatedWith.WEB_BRIDGE_ONBOARDING,
            -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.CATALOG_CONNECT,
                        displayName = stringTranslator.get("product_change_history.automated_update_source.catalog_connect"),
                    ),
                )
            }
            CreatedWith.PRODUCT_MANAGEMENT_SYSTEM_OPERATIONS -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.PRODUCT_MANAGEMENT_SYSTEM_OPERATION,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.product_management_system_operation",
                        ),
                    ),
                )
            }
            CreatedWith.ORDER_MANAGEMENT -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.ORDER_MANAGEMENT,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.order_management",
                        ),
                    ),
                )
            }
            /*
             * For all of the below change sources, we expect that there is an api partner token or a user token
             * stored along with the change source, meaning that we would return either an api partner actor or a user actor. The following
             * cases are a safety measure in case this is not true in the future.
             */
            CreatedWith.EXTERNAL_API, CreatedWith.EXTERNAL_API_V2 -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.EXTERNAL_API,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.external_api",
                        ),
                    ),
                )
            }
            CreatedWith.BRAND_MCP -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.BRAND_MCP,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.brand_mcp",
                        ),
                    ),
                )
            }
            CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
            CreatedWith.BRAND_PORTAL_INVENTORY_PAGE,
            CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY,
            CreatedWith.SINGLE_PRODUCT_EDITOR,
            CreatedWith.BULK_PRODUCT_EDITOR,
            CreatedWith.LISTING_QUALITY_BULK_EDITOR,
            -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.BRAND_PORTAL,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.brand_portal",
                        ),
                    ),
                )
            }
            CreatedWith.ADMIN, CreatedWith.ADMIN_BULK_IMPORT_CSV -> {
                ProductChangeHistoryActor(
                    faireUser = FaireUser(
                        type = FaireUser.UserType.ADMIN,
                    ),
                )
            }
            CreatedWith.CONTENT_RECOMMENDATION -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.CONTENT_RECOMMENDATION,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.content_recommendation",
                        ),
                    ),
                )
            }
            CreatedWith.BRAND_INVOICE -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.BRAND_INVOICE,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.brand_invoice",
                        ),
                    ),
                )
            }
            CreatedWith.UNLISTED_PRODUCTS -> {
                ProductChangeHistoryActor(
                    faireAutomatedUpdateSource = FaireAutomatedUpdateSource(
                        type = AutomatedUpdateSourceType.UNLISTED_PRODUCTS,
                        displayName = stringTranslator.get(
                            "product_change_history.automated_update_source.unlisted_products",
                        ),
                    ),
                )
            }
            CreatedWith.PURCHASE_ORDER,
            CreatedWith.PRICING_PARITY_REFERENCE_PRICES_APPLIED,
            CreatedWith.CREATED_WITH_UNKNOWN,
            null,
            -> {
                logger.error("Unsupported change source ${entry.changeSource} for entry with version id: ${entry.versionId}")
                null
            }
        }
    }
}
