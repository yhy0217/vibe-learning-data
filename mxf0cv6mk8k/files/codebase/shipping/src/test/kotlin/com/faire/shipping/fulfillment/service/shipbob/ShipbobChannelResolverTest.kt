package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isIllegalStateException
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobChannel
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobChannelResolverTest {

    private val nonProdEnv = FakeEnv()
    private val prodEnv = FakeEnv(name = Env.PRODUCTION)

    @Test
    fun `returns channel ID when name and application name match exactly`() {
        val channelResolver = createChannelResolver(
            channels = listOf(
                ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
            ),
        )

        assertThat(channelResolver.fetchChannelId("Bearer token")).isEqualTo("123")
    }

    @Test
    fun `returns channel ID using case-insensitive matching`() {
        val channelResolver = createChannelResolver(
            channels = listOf(
                ShipbobChannel(id = 789, name = "faire", applicationName = "fulfilled by faire (Faire)", scopes = null),
            ),
        )

        assertThat(channelResolver.fetchChannelId("Bearer token")).isEqualTo("789")
    }

    @Test
    fun `selects correct channel when multiple channels share the name Faire`() {
        val channelResolver = createChannelResolver(
            channels = listOf(
                ShipbobChannel(id = 100, name = "Faire", applicationName = "Trackstar", scopes = null),
                ShipbobChannel(id = 200, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
            ),
        )

        assertThat(channelResolver.fetchChannelId("Bearer token")).isEqualTo("200")
    }

    @Test
    fun `falls back to name-only match in non-production when application name differs`() {
        val channelResolver = createChannelResolver(
            channels = listOf(
                ShipbobChannel(id = 999, name = "Faire", applicationName = "Staging App", scopes = null),
            ),
        )

        assertThat(channelResolver.fetchChannelId("Bearer token")).isEqualTo("999")
    }

    @Test
    fun `throws in production when strict match fails even if relaxed match would succeed`() {
        val channelResolver = createChannelResolver(
            env = prodEnv,
            channels = listOf(
                ShipbobChannel(id = 999, name = "Faire", applicationName = "Staging App", scopes = null),
            ),
        )

        assertThatThrownBy {
            channelResolver.fetchChannelId("Bearer token")
        }.isIllegalStateException(
            "No channel matching name='Faire' and applicationName='Fulfilled By Faire (Faire)' found. " +
                "Available channels: [Faire (Staging App)]",
        )
    }

    @Test
    fun `throws when no channel has the name Faire`() {
        val channelResolver = createChannelResolver(
            channels = listOf(
                ShipbobChannel(id = 456, name = "Other Channel", applicationName = "Other App", scopes = null),
            ),
        )

        assertThatThrownBy {
            channelResolver.fetchChannelId("Bearer token")
        }.isIllegalStateException(
            "No channel named 'Faire' found. Available channels: [Other Channel (Other App)]",
        )
    }

    @Test
    fun `throws when Faire channel has null application name`() {
        val channelResolver = createChannelResolver(
            channels = listOf(
                ShipbobChannel(id = 456, name = "Faire", applicationName = null, scopes = null),
            ),
        )

        assertThatThrownBy {
            channelResolver.fetchChannelId("Bearer token")
        }.isIllegalStateException(
            "No channel named 'Faire' found. Available channels: [Faire (null)]",
        )
    }

    private fun createChannelResolver(channels: List<ShipbobChannel>, env: Env = nonProdEnv): ShipbobChannelResolver {
        val api = FakeShipbobServiceApi()
        for (channel in channels) {
            api.addChannel(channel)
        }
        return ShipbobChannelResolver(api, env)
    }
}
