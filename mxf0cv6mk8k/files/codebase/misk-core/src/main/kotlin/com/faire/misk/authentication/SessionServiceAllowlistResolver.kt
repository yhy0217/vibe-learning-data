package com.faire.misk.authentication

import com.faire.core.session.NoSession
import com.faire.core.session.UserSession
import misk.MiskCaller
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.Authenticated
import kotlin.reflect.KClass

/** The services and capabilities that an action's access annotations allow, not counting [UserSession] or [NoSession]. */
internal data class SessionServiceAllowlist(
    val services: Set<String>,
    val capabilities: Set<String>,
    val allowAnyUser: Boolean,
) {
    fun allows(caller: MiskCaller?): Boolean =
        caller != null &&
            ((allowAnyUser && caller.user != null) || caller.isService(services) || caller.hasCapability(capabilities))
}

/**
 * Resolves the allowlist that an action declares next to [UserSession] or [NoSession].
 *
 * Misk merges all access annotations on an action, and [FaireAuthModule] binds [UserSession] and [NoSession] to allow
 * any service and any user, so Misk does not enforce the allowlist of annotations such as [BackendAccess].
 */
internal object SessionServiceAllowlistResolver {
    fun resolve(
        annotations: List<Annotation>,
        entriesByAnnotation: Map<KClass<out Annotation>, AccessAnnotationEntry>,
    ): SessionServiceAllowlist? {
        if (annotations.none { it is UserSession || it is NoSession }) return null

        val declaredEntries = annotations.mapNotNull { annotation ->
            when (annotation) {
                is UserSession, is NoSession -> null
                is Authenticated -> AccessAnnotationEntry(
                    annotation = Authenticated::class,
                    services = annotation.services.toList(),
                    capabilities = annotation.capabilities.toList(),
                    allowAnyService = annotation.allowAnyService,
                    allowAnyUser = annotation.allowAnyUser,
                )
                else -> entriesByAnnotation[annotation.annotationClass]
            }
        }
        if (declaredEntries.any { it.allowAnyService }) return null

        val allowlist = SessionServiceAllowlist(
            services = declaredEntries.flatMapTo(mutableSetOf()) { it.services },
            capabilities = declaredEntries.flatMapTo(mutableSetOf()) { it.capabilities },
            allowAnyUser = declaredEntries.any { it.allowAnyUser },
        )
        return allowlist.takeIf { it.services.isNotEmpty() || it.capabilities.isNotEmpty() }
    }
}
