package com.faire.misk.authentication

import com.faire.capabilities.CapabilitiesClient.CapabilityResult
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AUTH)
internal class SsoCapabilitiesClientTest {

    private val sessionDataProvider = mockk<SessionDataProvider>()

    @Test
    fun `returns HAS_CAPABILITIES when user has all required capabilities via group mapping`() {
        val sessionData = SsoSessionData(
            sub = "user-1",
            jti = "jti-1",
            groups = setOf("admins"),
            email = "admin@faire.com",
        )
        every { sessionDataProvider.get() } returns sessionData

        val config = object : SsoTeamsConfiguration {
            override val groupMappings = listOf(
                SsoGroupCapabilityMapping("admins", setOf(CapabilityEnum.DEFAULT_EMPLOYEE)),
            )
        }

        val client = SsoCapabilitiesClient(sessionDataProvider, setOf(config))
        val result = client.hasCapabilities(
            userToken = "user-1".toToken<USER>(),
            accountUserToken = null,
            capabilitiesRequired = setOf(CapabilityEnum.DEFAULT_EMPLOYEE),
        )

        assertThat(result.capabilityResult).isEqualTo(CapabilityResult.HAS_CAPABILITIES)
        assertThat(result.missingCapabilities).isEmpty()
    }

    @Test
    fun `returns DENIED_CAPABILITIES when user is missing required capabilities`() {
        val sessionData = SsoSessionData(
            sub = "user-2",
            jti = "jti-2",
            groups = setOf("viewers"),
            email = "viewer@faire.com",
        )
        every { sessionDataProvider.get() } returns sessionData

        val config = object : SsoTeamsConfiguration {
            override val groupMappings = listOf(
                SsoGroupCapabilityMapping("viewers", setOf(CapabilityEnum.DEFAULT_EMPLOYEE)),
            )
        }

        val client = SsoCapabilitiesClient(sessionDataProvider, setOf(config))
        val result = client.hasCapabilities(
            userToken = "user-2".toToken<USER>(),
            accountUserToken = null,
            capabilitiesRequired = setOf(CapabilityEnum.DEFAULT_EMPLOYEE, CapabilityEnum.ADMIN_EDIT_BRANDS),
        )

        assertThat(result.capabilityResult).isEqualTo(CapabilityResult.DENIED_CAPABILITIES)
        assertThat(result.missingCapabilities).containsExactly(CapabilityEnum.ADMIN_EDIT_BRANDS.name)
    }

    @Test
    fun `returns NO_ACCESS_TO_CAPABILITIES when session data is not SsoSessionData`() {
        every { sessionDataProvider.get() } returns null

        val client = SsoCapabilitiesClient(sessionDataProvider, setOf())
        val result = client.hasCapabilities(
            userToken = "user-3".toToken<USER>(),
            accountUserToken = null,
            capabilitiesRequired = setOf(CapabilityEnum.DEFAULT_EMPLOYEE),
        )

        assertThat(result.capabilityResult).isEqualTo(CapabilityResult.NO_ACCESS_TO_CAPABILITIES)
    }

    @Test
    fun `resolves capabilities from multiple configurations`() {
        val sessionData = SsoSessionData(
            sub = "user-4",
            jti = "jti-4",
            groups = setOf("team-a", "team-b"),
            email = "multi@faire.com",
        )
        every { sessionDataProvider.get() } returns sessionData

        val config1 = object : SsoTeamsConfiguration {
            override val groupMappings = listOf(
                SsoGroupCapabilityMapping("team-a", setOf(CapabilityEnum.DEFAULT_EMPLOYEE)),
            )
        }
        val config2 = object : SsoTeamsConfiguration {
            override val groupMappings = listOf(
                SsoGroupCapabilityMapping("team-b", setOf(CapabilityEnum.ADMIN_EDIT_BRANDS)),
            )
        }

        val client = SsoCapabilitiesClient(sessionDataProvider, setOf(config1, config2))
        val result = client.hasCapabilities(
            userToken = "user-4".toToken<USER>(),
            accountUserToken = null,
            capabilitiesRequired = setOf(CapabilityEnum.DEFAULT_EMPLOYEE, CapabilityEnum.ADMIN_EDIT_BRANDS),
        )

        assertThat(result.capabilityResult).isEqualTo(CapabilityResult.HAS_CAPABILITIES)
    }

    @Test
    fun `ignores groups not in session data`() {
        val sessionData = SsoSessionData(
            sub = "user-5",
            jti = "jti-5",
            groups = setOf("team-a"),
            email = "user5@faire.com",
        )
        every { sessionDataProvider.get() } returns sessionData

        val config = object : SsoTeamsConfiguration {
            override val groupMappings = listOf(
                SsoGroupCapabilityMapping("team-a", setOf(CapabilityEnum.DEFAULT_EMPLOYEE)),
                SsoGroupCapabilityMapping("team-x", setOf(CapabilityEnum.ADMIN_EDIT_BRANDS)),
            )
        }

        val client = SsoCapabilitiesClient(sessionDataProvider, setOf(config))
        val result = client.hasCapabilities(
            userToken = "user-5".toToken<USER>(),
            accountUserToken = null,
            capabilitiesRequired = setOf(CapabilityEnum.ADMIN_EDIT_BRANDS),
        )

        assertThat(result.capabilityResult).isEqualTo(CapabilityResult.DENIED_CAPABILITIES)
        assertThat(result.missingCapabilities).containsExactly(CapabilityEnum.ADMIN_EDIT_BRANDS.name)
    }
}
