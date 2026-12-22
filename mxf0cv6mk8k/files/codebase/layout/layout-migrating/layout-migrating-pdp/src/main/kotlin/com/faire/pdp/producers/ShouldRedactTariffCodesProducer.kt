package com.faire.pdp.producers

import com.faire.capabilities.CapabilitiesClient
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ShouldRedactTariffCodes

/**
 * Producer that determines whether tariff codes should be redacted from product options.
 *
 * Tariff codes are visible to:
 * - Brands (viewing their own products)
 * - Faire workers (admins/employees for support and operations)
 *
 * Tariff codes are redacted for:
 * - Retailers
 * - Logged out / anonymous users
 */
@Singleton
class ShouldRedactTariffCodesProducer @Inject internal constructor(
    private val capabilitiesClient: CapabilitiesClient,
) : Producer {

    @Produces
    @ShouldRedactTariffCodes
    fun produces(sessionData: SessionData): Boolean {
        // Faire workers (admins/employees) can always see tariff codes
        if (capabilitiesClient.isFaireWorker(sessionData)) {
            return false
        }

        // Brands can see tariff codes for their products
        if (sessionData.brandOrEditAsBrandToken != null) {
            return false
        }

        // Everyone else (retailers, logged out users) cannot see tariff codes
        return true
    }
}
