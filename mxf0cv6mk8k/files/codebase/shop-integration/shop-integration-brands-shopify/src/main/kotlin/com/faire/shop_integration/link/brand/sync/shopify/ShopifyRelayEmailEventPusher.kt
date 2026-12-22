package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.common.TokenCharGenerators
import com.faire.common.toExtendedIso8601
import com.faire.core.email.EmailAddress
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.jobqueue.amazonsqs.QueueId
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisher
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.syncpos.shopify.DbShopifyShopId
import com.faire.shop_integration.syncpos.shopify.ShopifyShopIdQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import com.google.common.hash.Hashing
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.exception.ConstraintViolationException
import org.jetbrains.annotations.VisibleForTesting
import java.time.Duration

private object MessageConstants {
    // Metadata constants
    const val VERSION = "version"
    const val UNSTABLE = "unstable"
    const val API_CLIENT_ID = "api_client_id"
    const val SHOP_ID = "shop_id"

    // Body constants
    const val EVENT_TYPE = "event_type"
    const val IDENTITY_COLLECTED = "identity_collected"
    const val EVENT_TIME = "event_time"
    const val EVENT_ID = "event_id"
    const val EMAIL = "email"
    const val HASHED_EMAIL = "${EMAIL}_sha256"
}

private const val GMAIL_DOMAIN = "gmail.com"

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

@Singleton
internal class ShopifyRelayEmailEventPusher @Inject private constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val clock: Clock,
    private val configVars: ConfigVars,
    private val gson: Gson,
    private val shopifyClient: ShopifyClient,
    private val sqsMessageQueuePublisher: SqsMessageQueuePublisher,
    private val transactor: Transactor,
) {
    fun pushEmailIdentityEvent(customerEmail: EmailAddress, relayEmail: EmailAddress) {
        val posLinkToken = brandLinkScoping.posLinkToken

        val shopifyShopId = getShopifyShopId()
        if (shopifyShopId == null) {
            logger.error("No shop ID found for $posLinkToken, not sending relay email sync event to Shopify")
            return
        }

        val messageAttributes = buildMessageAttributes(
            shopifyShopId = shopifyShopId,
            customerEmail = customerEmail,
            relayEmail = relayEmail,
        )
        val message = sqsMessageQueuePublisher.createMessage(
            queueId = QueueId(configVars.getString(BackendConfigKey.SHOPIFY_EVENTSINK_SQS_QUEUE_URL)),
            body = gson.toJson(messageAttributes.body),
            delay = Duration.ZERO,
            metadata = messageAttributes.metadata,
            sideData = Unit,
        )

        val publishingThrowable = sqsMessageQueuePublisher.publishMessages(listOf(message)).throwable
        if (publishingThrowable != null) {
            logger.error(publishingThrowable, "SQS publishing failed for Shopify relay email sync for $posLinkToken")
        } else {
            logger.info("Sent Shopify customer identity message ${messageAttributes.eventToken} to SQS: $message")
        }
    }

    private fun getShopifyShopId(): ULong? {
        val shopIdFromDB = transactor.callReplicaReadOnly { session ->
            ShopifyShopIdQueries.singleOrNullByPosLinkId(session, brandLinkScoping.posLinkId)?.shopifyId
        }
        if (shopIdFromDB != null) return shopIdFromDB

        val shopIdFromApi = brandLinkScoping.posCredentials?.let { credentials ->
            shopifyClient.getShop(credentials).shop?.id?.toULong()
        }
        if (shopIdFromApi != null) {
            try {
                transactor.callPrimary { session ->
                    val dbPosLink = session.load(brandLinkScoping.posLinkId)
                    DbShopifyShopId.Factory.create(session, dbPosLink, shopIdFromApi)
                }
            } catch (_: ConstraintViolationException) {
                // Ignore, another thread already inserted the shop ID
            }
        }
        return shopIdFromApi
    }

    private fun buildMessageAttributes(
        shopifyShopId: ULong,
        customerEmail: EmailAddress,
        relayEmail: EmailAddress,
    ): MessageAttributes {
        val eventToken = TokenCharGenerators.SECURE.generate()
        val messageBody = mapOf(
            MessageConstants.EVENT_TYPE to MessageConstants.IDENTITY_COLLECTED,
            MessageConstants.EVENT_TIME to clock.currentDateTime().toExtendedIso8601(),
            MessageConstants.EVENT_ID to eventToken,
            MessageConstants.EMAIL to normalizeEmailAddressForShopify(relayEmail),
            MessageConstants.HASHED_EMAIL to hashEmailAddress(normalizeEmailAddressForShopify(customerEmail)),
        )
        val messageMetadata = mapOf(
            MessageConstants.VERSION to MessageConstants.UNSTABLE,
            MessageConstants.API_CLIENT_ID to configVars.getString(BackendConfigKey.SHOPIFY_SALES_CHANNEL_APP_ID),
            MessageConstants.SHOP_ID to shopifyShopId.toString(),
        )
        return MessageAttributes(
            eventToken = eventToken,
            body = messageBody,
            metadata = messageMetadata,
        )
    }

    private data class MessageAttributes(
        val eventToken: String,
        val body: Map<String, String>,
        val metadata: Map<String, String>,
    )

    companion object {
        @VisibleForTesting
        fun normalizeEmailAddressForShopify(emailAddress: EmailAddress): String {
            val isGmailDomain = emailAddress.domainPart().trim().lowercase() == GMAIL_DOMAIN

            // Shopify removes dots & sub-addresses from Gmail addresses ONLY
            val maybeStrippedEmailAddress = if (isGmailDomain) {
                val localPartWithoutDots = emailAddress.localPart().replace(".", "")
                EmailAddress("$localPartWithoutDots@$GMAIL_DOMAIN").stripSubAddress()
            } else {
                emailAddress.emailAddress
            }

            // But they trim & lowercase all addresses
            return maybeStrippedEmailAddress
                .trim()
                .lowercase()
        }

        @VisibleForTesting
        fun hashEmailAddress(emailAddress: String): String {
            return Hashing.sha256()
                .hashString(emailAddress, Charsets.UTF_8)
                .toString()
        }
    }
}
