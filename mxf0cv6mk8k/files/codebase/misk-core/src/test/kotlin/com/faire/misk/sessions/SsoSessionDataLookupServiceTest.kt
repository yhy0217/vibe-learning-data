package com.faire.misk.sessions

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.misk.authentication.SsoSessionData
import com.faire.misk.authentication.SsoUserAuthenticator
import com.faire.misk.sessions.SsoSessionDataLookupService.Companion.GROUPS_HEADER
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Unit tests for [SsoSessionDataLookupService]. Complements [SsoSessionDataTest], which only
 * tests the [SsoSessionData] data object — here we exercise how the lookup service maps
 * oauth2-proxy headers into [SsoSessionData].
 */
@TagProductArea(ProductArea.AUTH)
internal class SsoSessionDataLookupServiceTest {

    private val requestInfoScope = mockk<ActionScopedOptional<RequestInformation>>()
    private val service = SsoSessionDataLookupService(requestInfoScope)

    @Test
    fun `returns null when there is no RequestInformation in scope`() {
        every { requestInfoScope.getIfInScope() } returns null

        assertThat(service.getExistingSessionData("any", null, null, logWhenNoSessionProvided = false)).isNull()
    }

    @Test
    fun `email and groups headers populate SsoSessionData`() {
        val requestInfo = stubRequest(
            headers = mapOf(
                SsoUserAuthenticator.EMAIL_HEADER to "user@faire.com",
                GROUPS_HEADER to "g1, g2 , ,g3",
            ),
        )
        every { requestInfoScope.getIfInScope() } returns requestInfo

        val result = service.getExistingSessionData(null, null, null, logWhenNoSessionProvided = false)

        assertThat(result).isNotNull()
        val sso = result!!.sessionData as SsoSessionData
        assertThat(sso.email).isEqualTo("user@faire.com")
        assertThat(sso.sub).isEqualTo("user@faire.com")
        assertThat(sso.groups).containsExactlyInAnyOrder("g1", "g2", "g3")
        assertThat(result.authenticationToken).isNull()
    }

    @Test
    fun `groups header empties produce an empty set`() {
        val requestInfo = stubRequest(
            headers = mapOf(SsoUserAuthenticator.EMAIL_HEADER to "user@faire.com"),
        )
        every { requestInfoScope.getIfInScope() } returns requestInfo

        val result = service.getExistingSessionData(null, null, null, logWhenNoSessionProvided = false)

        val sso = result!!.sessionData as SsoSessionData
        assertThat(sso.groups).isEmpty()
    }

    @Test
    fun `returns null when no identity headers are present`() {
        val requestInfo = stubRequest(headers = mapOf())
        every { requestInfoScope.getIfInScope() } returns requestInfo

        assertThat(service.getExistingSessionData(null, null, null, logWhenNoSessionProvided = false)).isNull()
    }

    @Test
    fun `createNewSessionData returns the same identity when one is present in request headers`() {
        val requestInfo = stubRequest(
            headers = mapOf(SsoUserAuthenticator.EMAIL_HEADER to "user@faire.com"),
        )
        every { requestInfoScope.getIfInScope() } returns requestInfo

        val result = service.createNewSessionData()

        val sso = result.sessionData as SsoSessionData
        assertThat(sso.email).isEqualTo("user@faire.com")
    }

    @Test
    fun `createNewSessionData returns an anonymous SsoSessionData when there is no identity in scope`() {
        every { requestInfoScope.getIfInScope() } returns null

        val result = service.createNewSessionData()

        val sso = result.sessionData as SsoSessionData
        assertThat(sso.sub).isEqualTo("anonymous")
        assertThat(sso.email).isEqualTo("anonymous")
        assertThat(sso.groups).isEmpty()
    }

    private fun stubRequest(headers: Map<String, String>): RequestInformation {
        val info = mockk<RequestInformation>()
        every { info.getHeader(any()) } answers { headers[firstArg<String>()] }
        return info
    }
}
