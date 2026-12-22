package com.faire.misk.authentication

import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.authentication.CrossEnvSignedRequestsAuthenticator.Companion.CROSS_ENV_SERVICE_NAME
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.MiskCallerAuthenticator

/**
 * Provides internal service auth.
 *
 * This module contains a caller authenticator that always returns non-null, so caller authenticators installed
 * afterwards will never run.
 */
internal class InternalServiceAuthModule : KAbstractModule() {
    override fun configure() {
        install(AccessControlInstallOnceModule)

        multibind<MiskCallerAuthenticator>().to<InternalServiceAuthenticator>()
        multibind<MiskCallerAuthenticator>().to<CrossEnvSignedRequestsAuthenticator>()

        // Explicitly bind this to an empty set of services.
        // This causes the annotation to allow _any_ service to access an endpoint,
        // but it must identify as a service -- unidentified connections will be rejected
        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<AnyServiceAccess>(
                capabilities = listOf(InternalServiceAuthenticator.CAPABILITY_VERIFIED_INTERNAL_SERVICE),
            ),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<BackendAccess>(services = listOf("backend", "backend-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<BrandsAccess>(services = listOf("brands", "brands-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<ShopIntegrationAccess>(services = listOf("shop-integration", "shop-integration-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<CatalogsAccess>(services = listOf("catalogs", "catalogs-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<CartsAccess>(services = listOf("carts", "carts-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<CrossEnvAccess>(services = listOf(CROSS_ENV_SERVICE_NAME)),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<LayoutAccess>(services = listOf("layout", "layout-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<ShippingAccess>(services = listOf("shipping", "shipping-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<InferenceAccess>(services = listOf("inference", "inference-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<CrmAccess>(services = listOf("crm", "crm-worker")),
        )

        multibind<AccessAnnotationEntry>().toInstance(
            AccessAnnotationEntry<RetailersAccess>(services = listOf("retailers", "retailers-worker")),
        )

        // This must always be the last [MiskCallerAuthenticator] bound! It always returns a non-null value so misk stops
        // checking other authenticators after this one.
        multibind<MiskCallerAuthenticator>().to<InternalFallbackAuthenticator>()
    }
}
