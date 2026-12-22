package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException.Companion.conflict
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueuePushProductsJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.service.FulfillmentExchangeAccessCodeRequest
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

@Singleton
internal class ShipbobOnboardingService @Inject constructor(
    private val shipbobFulfillmentVendorOauthClient: ShipbobFulfillmentVendorOauthClient,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val jobPublisher: JobPublisher,
    private val shipbobWebhookSubscriptionService: ShipbobWebhookSubscriptionService,
    private val shipbobChannelResolver: ShipbobChannelResolver,
) {
    fun handleOauthCallback(brandToken: Token<BRAND>, authorizationCode: String, redirectUri: String) {
        // Exchange the authorization code for an access token and refresh token
        val tokenExchangeResponse = shipbobFulfillmentVendorOauthClient.exchangeAccessCode(
            FulfillmentExchangeAccessCodeRequest(
                accessCode = authorizationCode,
                redirectUri = redirectUri,
            ),
        )

        val vendorChannelId = shipbobChannelResolver.fetchChannelId(
            authorization = "Bearer ${tokenExchangeResponse.accessToken}",
        )

        // Store the tokens, channel ID, and create default sync settings in a single transaction
        transactor.callPrimary { session ->
            requireChannelNotLinkedToAnotherBrand(
                session = session,
                brandToken = brandToken,
                vendorChannelId = vendorChannelId,
            )

            // This could be an update if the brand is in the process of reconnecting their ShipBob account
            dbFulfillmentCredentialsFactory.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString(tokenExchangeResponse.accessToken),
                refreshToken = tokenExchangeResponse.refreshToken?.let { token -> SecretString(token) },
                accessTokenExpiresAt = tokenExchangeResponse.accessTokenExpiresAt,
                refreshTokenExpiresAt = tokenExchangeResponse.refreshTokenExpiresAt,
                vendorChannelId = vendorChannelId,
            )

            // Create default sync settings (PRODUCT_SYNC enabled, others disabled)
            fulfillmentSyncSettingsService.createDefaultsForOnboardingInSession(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        // Configure webhooks now that we have credentials stored (use the freshly exchanged token: replica reads
        // can lag behind the primary write above and yield no credentials briefly).
        shipbobWebhookSubscriptionService.configureWebhooksForBrand(
            brandToken = brandToken,
            oauthAccessToken = SecretString(tokenExchangeResponse.accessToken),
        )

        // Trigger a push of all the brand's products to ShipBob now that onboarding is complete
        jobPublisher.publish(FulfillmentEnqueuePushProductsJob(brandToken, FulfillmentVendor.SHIPBOB))
    }

    private fun requireChannelNotLinkedToAnotherBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        vendorChannelId: String,
    ) {
        val linkedBrandTokens = FulfillmentCredentialsQueries.listLinkedBrandTokensByVendorChannelId(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            vendorChannelId = vendorChannelId,
        )
        val otherBrandTokens = linkedBrandTokens - brandToken
        if (brandToken !in linkedBrandTokens && otherBrandTokens.isNotEmpty()) {
            logger.warn(
                "ShipBob OAuth rejected because the ShipBob channel is already linked to another brand",
                mapOf(
                    "brandToken" to brandToken.id,
                    "vendorChannelId" to vendorChannelId,
                    "linkedBrandTokens" to otherBrandTokens.joinToString { it.id },
                ),
            )
            throw conflict("This ShipBob account is already connected to another Faire brand")
        }
    }
}
