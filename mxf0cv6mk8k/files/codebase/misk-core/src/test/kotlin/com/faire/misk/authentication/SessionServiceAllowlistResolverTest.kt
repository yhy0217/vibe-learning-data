package com.faire.misk.authentication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.NoSession
import com.faire.core.session.UserSession
import misk.MiskCaller
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.Authenticated
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AUTH)
internal class SessionServiceAllowlistResolverTest {
    @Test
    fun `returns null without a session annotation`() {
        assertThat(resolve(BackendAccess())).isNull()
    }

    @Test
    fun `returns null for a session annotation alone`() {
        assertThat(resolve(UserSession())).isNull()
    }

    @Test
    fun `resolves the services of an access annotation next to UserSession`() {
        assertThat(resolve(BackendAccess(), UserSession()))
            .isEqualTo(
                SessionServiceAllowlist(
                    services = BACKEND_SERVICES.toSet(),
                    capabilities = setOf(),
                    allowAnyUser = false,
                ),
            )
    }

    @Test
    fun `resolves the capabilities of an access annotation next to NoSession`() {
        assertThat(resolve(AnyServiceAccess(), NoSession()))
            .isEqualTo(
                SessionServiceAllowlist(
                    services = setOf(),
                    capabilities = setOf(VERIFIED_CAPABILITY),
                    allowAnyUser = false,
                ),
            )
    }

    @Test
    fun `resolves the services of Authenticated next to UserSession`() {
        assertThat(resolve(Authenticated(services = arrayOf(AI_TOOLS_SERVICE)), UserSession()))
            .isEqualTo(
                SessionServiceAllowlist(
                    services = setOf(AI_TOOLS_SERVICE),
                    capabilities = setOf(),
                    allowAnyUser = false,
                ),
            )
    }

    @Test
    fun `returns null when another annotation allows any service`() {
        assertThat(resolve(Authenticated(services = arrayOf(AI_TOOLS_SERVICE), allowAnyService = true), UserSession()))
            .isNull()
    }

    @Test
    fun `keeps the service allowlist when another annotation allows any user`() {
        val allowlist =
            resolve(Authenticated(services = arrayOf(AI_TOOLS_SERVICE), allowAnyUser = true), UserSession())!!

        assertThat(allowlist.allows(MiskCaller(user = USER))).isTrue()
        assertThat(allowlist.allows(MiskCaller(service = AI_TOOLS_SERVICE))).isTrue()
        assertThat(allowlist.allows(MiskCaller(service = OTHER_SERVICE))).isFalse()
    }

    @Test
    fun `allows only listed services`() {
        val allowlist = resolve(BackendAccess(), UserSession())!!

        assertThat(allowlist.allows(MiskCaller(service = BACKEND_SERVICES.first()))).isTrue()
        assertThat(allowlist.allows(MiskCaller(service = OTHER_SERVICE, capabilities = setOf(VERIFIED_CAPABILITY))))
            .isFalse()
        assertThat(allowlist.allows(MiskCaller(service = INGRESS_SERVICE))).isFalse()
        assertThat(allowlist.allows(MiskCaller(user = USER))).isFalse()
        assertThat(allowlist.allows(null)).isFalse()
    }

    @Test
    fun `allows callers with a listed capability`() {
        val allowlist = resolve(AnyServiceAccess(), UserSession())!!

        assertThat(allowlist.allows(MiskCaller(service = OTHER_SERVICE, capabilities = setOf(VERIFIED_CAPABILITY))))
            .isTrue()
        assertThat(allowlist.allows(MiskCaller(service = INGRESS_SERVICE))).isFalse()
    }

    private fun resolve(vararg annotations: Annotation): SessionServiceAllowlist? =
        SessionServiceAllowlistResolver.resolve(annotations.toList(), ENTRIES_BY_ANNOTATION)
}

private const val VERIFIED_CAPABILITY = InternalServiceAuthenticator.CAPABILITY_VERIFIED_INTERNAL_SERVICE
private const val AI_TOOLS_SERVICE = "ai-tools"
private const val OTHER_SERVICE = "search"
private const val INGRESS_SERVICE = "_ingress"
private const val USER = "user@faire.com"
private val BACKEND_SERVICES = listOf("backend", "backend-worker")

private val ENTRIES_BY_ANNOTATION = listOf(
    AccessAnnotationEntry<UserSession>(allowAnyService = true, allowAnyUser = true),
    AccessAnnotationEntry<NoSession>(allowAnyService = true, allowAnyUser = true),
    AccessAnnotationEntry<BackendAccess>(services = BACKEND_SERVICES),
    AccessAnnotationEntry<AnyServiceAccess>(capabilities = listOf(VERIFIED_CAPABILITY)),
).associateBy { it.annotation }
