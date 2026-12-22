package com.faire.shipping.fulfillment.service.shipbob

import com.faire.BaseDomainProvider
import com.faire.BaseUrlProvider
import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.forbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.persistence.SecretString
import com.faire.secret_config_vars.BackendSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobCreateWebhookRequest
import com.faire.vendor.shipbob.models.ShipbobWebhookSubscription
import com.faire.vendor.shipbob.models.ShipbobWebhookTopic
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val BRAND_WEBHOOK_PATH = "/api/shipbob/webhook"
private const val WEBHOOK_PAGE_SIZE = 50
private const val WEBHOOK_DESCRIPTION = "Faire fulfillment webhook"

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobWebhookSubscriptionService @Inject constructor(
    private val shipbobServiceApi: ShipbobServiceApi,
    private val fulfillmentAuthenticationService: FulfillmentAuthenticationService,
    private val baseUrlProvider: BaseUrlProvider,
    private val secretConfigVars: SecretConfigVars,
    private val env: Env,
) {
    /**
     * Configures latest shipbob webhook config for a given Faire Brand account by:
     * 1. Deleting all existing Faire brand webhooks (those pointing to /api/shipbob/webhook)
     * 2. Creating new webhooks with latest secret value
     *
     * @param oauthAccessToken When set (e.g. immediately after OAuth token exchange), ShipBob API calls use this
     * access token instead of [FulfillmentAuthenticationService.getAccessToken], which reads from a replica and can
     * briefly return no row after a primary write.
     */
    fun configureWebhooksForBrand(
        brandToken: Token<BRAND>,
        oauthAccessToken: SecretString? = null,
    ) {
        logger.info("Configuring webhooks for brand", mapOf("brand_token" to brandToken.id))

        val authorization = getAuthorization(brandToken, oauthAccessToken)
        val brandWebhookUrl = getBrandWebhookUrl()
        val webhookSecret = getWebhookSecret()

        // Fetch all existing webhooks
        val existingWebhooks = fetchAllWebhooks(authorization)

        // Filter to only Faire brand webhooks
        val faireWebhooks = existingWebhooks.filter { isFaireBrandWebhook(it) }
        logger.info(
            "Found existing Faire brand webhooks to delete",
            mapOf(
                "total_webhooks" to existingWebhooks.size,
                "faire_webhooks" to faireWebhooks.size,
                "brand_token" to brandToken.id,
            ),
        )

        // Delete only Faire brand webhooks
        deleteFaireWebhooks(authorization, faireWebhooks)

        // Create updated webhooks
        val newWebhook = createWebhook(
            authorization,
            brandWebhookUrl,
            webhookSecret,
            listOf(
                ShipbobWebhookTopic.ORDER_SHIPPED,
                ShipbobWebhookTopic.ORDER_SHIPMENT_DELIVERED,
                ShipbobWebhookTopic.ORDER_SHIPMENT_EXCEPTION,
                ShipbobWebhookTopic.ORDER_SHIPMENT_ON_HOLD,
                ShipbobWebhookTopic.ORDER_SHIPMENT_CANCELLED,
            ),
        )

        logger.info(
            "Webhook configuration complete",
            mapOf(
                "brand_token" to brandToken.id,
                "deleted_count" to faireWebhooks.size,
                "created_webhook_id" to newWebhook.id,
            ),
        )
    }

    /**
     * Checks if a webhook subscription is pointing to a Faire domain and the Faire Brand account webhook endpoint.
     */
    internal fun isFaireBrandWebhook(webhook: ShipbobWebhookSubscription): Boolean {
        val parsedUrl = webhook.url.toHttpUrlOrNull() ?: return false

        // Check if the domain is a valid Faire domain and the path matches our brand webhook endpoint
        val path = parsedUrl.encodedPath.trimEnd('/')
        return BaseDomainProvider.isValidFaireDomain(env, parsedUrl.host) &&
            path == BRAND_WEBHOOK_PATH
    }

    private fun getAuthorization(
        brandToken: Token<BRAND>,
        oauthAccessToken: SecretString?,
    ): String {
        if (oauthAccessToken != null) {
            return "Bearer ${oauthAccessToken.value}"
        }
        val accessToken = fulfillmentAuthenticationService.getAccessToken(
            brandToken,
            FulfillmentVendor.SHIPBOB,
        ) ?: throw forbidden(
            "No ShipBob access token available for brand (brand_token=${brandToken.id})",
        )
        return "Bearer ${accessToken.value}"
    }

    private fun getBrandWebhookUrl(): String {
        val baseUrl = baseUrlProvider.getSubdomain(BaseUrlSubdomain.SHIPPING)
        return baseUrl.resolve(BRAND_WEBHOOK_PATH)!!.toString()
    }

    private fun getWebhookSecret(): String {
        return secretConfigVars.getSecretOrThrow(BackendSecretConfigKey.SHIPBOB_WEBHOOK_SECRET)
            .unsafelyDecode()
    }

    private fun fetchAllWebhooks(authorization: String): List<ShipbobWebhookSubscription> {
        val allWebhooks = mutableListOf<ShipbobWebhookSubscription>()
        var cursor: String? = null

        do {
            val response = shipbobServiceApi.getWebhooks(
                authorization = authorization,
                recordsPerPage = WEBHOOK_PAGE_SIZE,
                cursor = cursor,
            ).safeExecuteOrThrowBasedOnFailure { error(it) }

            allWebhooks.addAll(response.items)

            cursor = response.next?.extractCursorParam()
        } while (cursor != null)

        return allWebhooks
    }

    private fun deleteFaireWebhooks(
        authorization: String,
        webhooks: List<ShipbobWebhookSubscription>,
    ) {
        for (webhook in webhooks) {
            try {
                shipbobServiceApi.deleteWebhook(
                    authorization = authorization,
                    webhookId = webhook.id,
                ).safeExecuteOrThrowBasedOnFailure { error(it) }

                logger.debug(
                    messageSupplier = { "Deleted Faire webhook" },
                    metadataSupplier = { mapOf("webhook_id" to webhook.id, "url" to webhook.url) },
                )
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Failed to delete Faire webhook, continuing with others",
                    mapOf("webhook_id" to webhook.id, "url" to webhook.url),
                )
            }
        }
    }

    private fun createWebhook(
        authorization: String,
        url: String,
        secret: String,
        topics: List<ShipbobWebhookTopic>,
    ): ShipbobWebhookSubscription {
        val request = ShipbobCreateWebhookRequest(
            url = url,
            topics = topics,
            description = WEBHOOK_DESCRIPTION,
            secret = secret,
        )

        val webhook = shipbobServiceApi.createWebhook(
            authorization = authorization,
            request = request,
        ).safeExecuteOrThrowBasedOnFailure { error(it) }

        logger.info(
            "Created webhook subscription",
            mapOf("webhook_id" to webhook.id, "url" to url),
        )

        return webhook
    }
}
