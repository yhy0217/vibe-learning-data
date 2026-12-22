package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.vendor.shipbob.ShipbobServiceApi
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FAIRE_APPLICATION_NAME = "Fulfilled By Faire (Faire)"

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobChannelResolver @Inject constructor(
    private val shipbobServiceApi: ShipbobServiceApi,
    private val env: Env,
) {
    fun fetchChannelId(authorization: String): String {
        val response = shipbobServiceApi.getChannels(authorization)
            .safeExecuteOrThrowBasedOnFailure { error(it) }

        // Strict match: both channel name and application name must match.
        // This avoids picking up channels from other apps that also use the
        // channel name "Faire" unintentionally.
        val faireChannel = response.items.firstOrNull { channel ->
            channel.name.equals(FAIRE_CHANNEL_NAME, ignoreCase = true) &&
                channel.applicationName.equals(FAIRE_APPLICATION_NAME, ignoreCase = true)
        }
        if (faireChannel != null) return faireChannel.id.toString()

        if (env.isProduction) {
            throw IllegalStateException(
                "No channel matching name='$FAIRE_CHANNEL_NAME' and " +
                    "applicationName='$FAIRE_APPLICATION_NAME' found. " +
                    "Available channels: ${response.items.map { "${it.name} (${it.applicationName})" }}",
            )
        }

        // Non-production fallback: match by name only (application name may differ in staging).
        // Reject channels with null application name as misconfigured.
        val relaxedMatch = response.items.firstOrNull { channel ->
            channel.name.equals(FAIRE_CHANNEL_NAME, ignoreCase = true) &&
                channel.applicationName != null
        } ?: throw IllegalStateException(
            "No channel named '$FAIRE_CHANNEL_NAME' found. " +
                "Available channels: ${response.items.map { "${it.name} (${it.applicationName})" }}",
        )

        return relaxedMatch.id.toString()
    }

    companion object {
        const val FAIRE_CHANNEL_NAME = "Faire"
    }
}
