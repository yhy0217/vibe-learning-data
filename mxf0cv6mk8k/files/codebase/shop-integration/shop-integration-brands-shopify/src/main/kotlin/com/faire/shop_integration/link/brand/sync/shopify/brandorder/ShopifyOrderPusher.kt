package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.brand.crm.CoreCrmSetting
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullValues
import com.faire.core.email.EmailAddress
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.email_relayer.CreationEventType
import com.faire.email_relayer.client.EmailRelayerAliasService
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyCustomer
import com.faire.settings.Settings
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.converters.ConversionConstants
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbShopifyCustomerMatch
import com.faire.shop_integration.faire.brand.ShopifyCustomerMatchQueries
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_PERSISTED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyRelayEmailEventPusher
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.LinkCapability.CUSTOMER_PULL
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.ShopifyOrderData
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import com.google.gson.Gson
import com.squareup.wire.Message
import jakarta.inject.Inject
import java.util.Locale

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

private const val SHOPIFY_TAGS_SEPARATOR = ", "

internal abstract class ShopifyOrderPusher<ORDER_PROTO : Message<ORDER_PROTO, *>, DB_ORDER_ENTITY : DbEntity> {
    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var shopifyClient: ShopifyClient

    @Inject
    private lateinit var emailRelayerAliasService: EmailRelayerAliasService

    @Inject
    private lateinit var shopifyRelayEmailEventPusher: ShopifyRelayEmailEventPusher

    @Inject
    private lateinit var settings: Settings

    /** Set the customer id and email on the order proto and return the updated proto */
    protected abstract fun populateCustomerInfo(
        shopifyOrder: ORDER_PROTO,
        shopifyCustomerInfo: ShopifyCustomerInfo,
        linkingData: LinkingData,
    ): ORDER_PROTO

    /** Call the Shopify API to push the order to Shopify */
    protected abstract fun pushOrderToShopify(
        posCredentials: PosCredentials,
        orderToCreate: ORDER_PROTO,
    ): ShopifyOrderData<ORDER_PROTO>

    /** Create the database order entity that represents this Shopify order (if it doesn't actually exist),
     * and it's line items */
    protected abstract fun createDbOrderEntity(
        session: WriteSession,
        posLinkId: Id<DbPosLink>,
        order: ORDER_PROTO,
    ): DB_ORDER_ENTITY

    /** For the dbFaireBrandOrderMatch that represents the link between the Shopify order and Faire BrandOrder,
     * set the state as CREATE_PERSISTED and set the order on the match */
    protected abstract fun setMatchCreatePersisted(
        session: WriteSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
        dbOrderEntity: DB_ORDER_ENTITY,
    )

    protected fun fetchShopifyCustomerDataAndBuildShopifyCustomerToSync(
        shopifyCustomerInfo: ShopifyCustomerInfo,
        linkingData: LinkingData,
        faireCustomerAsShopifyCustomer: ShopifyCustomer,
    ): ShopifyCustomer {
        if (shopifyCustomerInfo.customerEmail == null) {
            return faireCustomerAsShopifyCustomer.copy(id = shopifyCustomerInfo.shopifyCustomerId)
        }

        val existingShopifyCustomerWithMatchingEmail = getShopifyCustomerWithMatchingEmail(
            customerEmail = shopifyCustomerInfo.customerEmail,
            linkingData = linkingData,
        )
        if (existingShopifyCustomerWithMatchingEmail != null) {
            return ShopifyCustomer(
                id = existingShopifyCustomerWithMatchingEmail.id,
                tags = existingShopifyCustomerWithMatchingEmail.mergeTags(faireCustomerAsShopifyCustomer),
            )
        }

        if (shopifyCustomerInfo.shareCustomerEmailOptIn) {
            return faireCustomerAsShopifyCustomer.copy(
                id = shopifyCustomerInfo.shopifyCustomerId,
                email = shopifyCustomerInfo.customerEmail,
            )
        }

        val parsedEmail = EmailAddress.parse(shopifyCustomerInfo.customerEmail)
            ?: throw IllegalArgumentException("Invalid email address")

        val relayEmail = getOrCreateRelayEmail(parsedEmail, linkingData)
        shopifyRelayEmailEventPusher.pushEmailIdentityEvent(customerEmail = parsedEmail, relayEmail = relayEmail)

        val existingShopifyCustomerWithMatchingRelayEmail = getShopifyCustomerWithMatchingEmail(
            customerEmail = relayEmail.emailAddress,
            linkingData = linkingData,
        )
        if (existingShopifyCustomerWithMatchingRelayEmail != null) {
            return ShopifyCustomer(
                id = existingShopifyCustomerWithMatchingRelayEmail.id,
                tags = existingShopifyCustomerWithMatchingRelayEmail.mergeTags(faireCustomerAsShopifyCustomer),
            )
        }

        return faireCustomerAsShopifyCustomer.copy(
            id = shopifyCustomerInfo.shopifyCustomerId,
            email = relayEmail.emailAddress,
        )
    }

    private fun getOrCreateRelayEmail(parsedEmail: EmailAddress, linkingData: LinkingData): EmailAddress {
        val brandToken = linkScoping.faireBrandToken
        val lowercaseEmail = EmailAddress(parsedEmail.emailAddress.lowercase(Locale.ROOT))
        val existingAlias = emailRelayerAliasService.getRelayEmailAliasAddress(parsedEmail, linkingData.merchantId)
            ?: emailRelayerAliasService.getRelayEmailAliasAddress(lowercaseEmail, brandToken.id)
        if (existingAlias != null) return existingAlias

        return if (settings.get(brandToken, CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030)) {
            createOrGetAlias(lowercaseEmail, brandToken.id)
        } else {
            createOrGetAlias(parsedEmail, linkingData.merchantId)
        }
    }

    private fun createOrGetAlias(emailAddress: EmailAddress, contextIdentifier: String): EmailAddress {
        return emailRelayerAliasService.createOrGetRelayEmailAliasAddress(
            emailAddress = emailAddress,
            contextIdentifier = contextIdentifier,
            creationEventType = CreationEventType.BRAND_ORDER_CREATION,
            brandToken = linkScoping.faireBrandToken.id,
        )
    }

    fun pushAndPersistOrder(
        shopifyOrderWithoutCustomer: ORDER_PROTO,
        linkingData: LinkingData,
        orderMatchId: Id<DbFaireBrandOrderMatch>,
        retailerToken: Token<RETAILER>,
        shopifyCustomerInfo: ShopifyCustomerInfo,
    ) {
        val shopifyOrderToCreate = populateCustomerInfo(
            shopifyOrder = shopifyOrderWithoutCustomer,
            shopifyCustomerInfo = shopifyCustomerInfo,
            linkingData = linkingData,
        )

        logger.filteredInfo(linkScoping.faireBrandToken) {
            "Attempting to push order with JSON to Shopify: ${gson.toJson(shopifyOrderToCreate)}"
        }

        val shopifyOrderData = pushOrderToShopify(
            checkNotNull(linkScoping.posCredentials),
            shopifyOrderToCreate,
        )

        val createdShopifyCustomerId = shopifyOrderData.customerId
        if (shopifyCustomerInfo.shopifyCustomerId == null
            || createdShopifyCustomerId != shopifyCustomerInfo.shopifyCustomerId
        ) {
            persistShopifyCustomerMapping(retailerToken, createdShopifyCustomerId!!)
        }

        logger.filteredInfo(linkScoping.faireBrandToken) {
            "Pushed order with customer to shopify: $shopifyOrderToCreate"
        }

        updateSuccessfulOrderCreate(orderMatchId)
        persistShopifyOrder(orderMatchId, shopifyOrderData)
    }

    /**
     * Do this in a separate transaction to insulate us against persistence failures.
     */
    private fun updateSuccessfulOrderCreate(orderMatchId: Id<DbFaireBrandOrderMatch>) {
        transactor.callPrimary { session ->
            val orderMatch = session.load(orderMatchId)
            // If another thread succeeded, don't need to transition.
            if (orderMatch.sync_state == CREATE_SUCCEEDED || orderMatch.sync_state == CREATE_PERSISTED) {
                return@callPrimary
            }
            orderMatch.syncStateManager.createSucceeded(clock.currentInstant())
            session.save(orderMatch)
        }
    }

    private fun persistShopifyOrder(
        orderMatchId: Id<DbFaireBrandOrderMatch>,
        shopifyOrderData: ShopifyOrderData<ORDER_PROTO>,
    ) {
        transactor.callPrimary { session ->
            val orderMatch = session.load(orderMatchId)
            val dbOrderEntity = createDbOrderEntity(
                session = session,
                posLinkId = linkScoping.posLinkId,
                order = shopifyOrderData.order,
            )
            // If another thread succeeded, don't need to transition. Still save the order in case we pulled any updates.
            if (orderMatch.sync_state == CREATE_PERSISTED) {
                return@callPrimary
            }
            setMatchCreatePersisted(session, orderMatch, dbOrderEntity)
            session.save(orderMatch)
        }
    }

    // If a user has been deleted in Shopify and we push it back in again
    // Shopify automatically re-creates the user with a new ID and we should save the new Id
    private fun persistShopifyCustomerMapping(
        retailerToken: Token<RETAILER>,
        shopifyId: Long,
    ) {
        val brandLinkId = linkScoping.brandLinkId
        val customerMappingId = transactor.callPrimary { session ->
            val match = ShopifyCustomerMatchQueries.findByRetailerAndBrand(
                session = session,
                brandLinkId = brandLinkId,
                retailerToken = retailerToken,
            ) ?: DbShopifyCustomerMatch(
                brandLink = session.load(brandLinkId),
                retailerToken = retailerToken,
                shopifyId = shopifyId,
            )
            match.shopify_id = shopifyId
            session.save(match)
            match.id
        }

        logger.filteredInfo(linkScoping.faireBrandToken) {
            "Saved user mapping to database:\n Mapping: $customerMappingId"
        }
    }

    private fun getShopifyCustomerWithMatchingEmail(customerEmail: String, linkingData: LinkingData): ShopifyCustomer? {
        if (CUSTOMER_PULL !in linkingData.abilities) {
            logger.warn { "Missing $CUSTOMER_PULL ability, cannot check if customer exists on Shopify" }
            return null
        }
        return try {
            val shopifyCustomers = shopifyClient.searchShopifyCustomersByEmail(
                posCredentials = checkNotNull(linkScoping.posCredentials),
                email = customerEmail,
            ).customers
            when (shopifyCustomers.size) {
                0 -> null
                1 -> shopifyCustomers.single()
                else -> {
                    logger.warn("Multiple customers found with email $customerEmail for ${linkingData.merchantId} on Shopify")

          /*
          Shopify matches any part of the email which can lead to multiple results from the search endpoint.
          As of 2024-04-18, Shopify does not return the email in the response because we do not have access to level
          2 protected customer data: https://shopify.dev/docs/apps/store/data-protection/protected-customer-data.
          If we gain access to this data this exact email check will be enough and we can drop the fallback checks.
          */
                    val customerWithExactMatchingEmail = shopifyCustomers.singleOrNull { it.email == customerEmail }
                    if (customerWithExactMatchingEmail != null) return customerWithExactMatchingEmail

                    // Reuse the customer with a Faire tag if it exists
                    val customerWithFaireTag = shopifyCustomers.associateWith { it.tags }
                        .mapNotNullValues { (_, tags) -> tags.split(SHOPIFY_TAGS_SEPARATOR) }
                        .entries
                        .singleOrNull { it.value.any { tag -> tag.equals(ConversionConstants.FAIRE, ignoreCase = true) } }
                    if (customerWithFaireTag != null) return customerWithFaireTag.key

                    // Fall back to the customer with the most orders
                    shopifyCustomers.maxBy { it.ordersCount ?: 0 }
                }
            }
        } catch (e: ApiFailureException) {
            logger.logFailure(e) { "Error searching for customer with email on Shopify" }
            null
        }
    }

    /**
     * Used to populate customer information on the Shopify order proto.
     */
    data class ShopifyCustomerInfo(
        val shopifyCustomerId: Long?,
        val customerEmail: String?,
        val shareCustomerEmailOptIn: Boolean,
    )
}

/**
 * Returns a string of tags merged from the receiver and [other].
 */
private fun ShopifyCustomer.mergeTags(other: ShopifyCustomer): String {
    val thisTags = this.tags?.split(SHOPIFY_TAGS_SEPARATOR)?.toSet().orEmpty()
    val otherTags = other.tags?.split(SHOPIFY_TAGS_SEPARATOR)?.toSet().orEmpty()
    return (thisTags union otherTags).joinToString(SHOPIFY_TAGS_SEPARATOR)
}
