package com.faire.carts.producers

import com.faire.core.env.FakeEnvModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.InformationMessage
import com.faire.settings.DefaultSettingsModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class PartialCheckoutMessageFactoryTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(TestSessionDataProviderModule())
        }
    }

    @Inject
    private lateinit var partialCheckoutMessageFactory: PartialCheckoutMessageFactory

    @Test
    fun `one shipment ready names it and counts the shipments under minimum`() {
        assertThat(create(false, true, false)).isEqualTo(
            InformationMessage(
                messagePrefix = "Shipment 2 is ready to check out.",
                text = "2 other shipments are under minimum.",
            ),
        )
    }

    @Test
    fun `several shipments ready are counted`() {
        assertThat(create(true, false, true)).isEqualTo(
            InformationMessage(
                messagePrefix = "2 shipments are ready to check out.",
                text = "One other shipment is under minimum.",
            ),
        )
    }

    @Test
    fun `no notice unless some, but not all, shipments check out`() {
        assertThat(create(true, true)).isNull()
        assertThat(create(false, false)).isNull()
        assertThat(create(true)).isNull()
    }

    private fun create(vararg isCheckoutEligible: Boolean): InformationMessage? {
        return partialCheckoutMessageFactory.create(
            isCheckoutEligible.mapIndexed { index, eligible ->
                ShipmentGroup(shortLabelFormatted = "Shipment ${index + 1}", isCheckoutEligible = eligible)
            },
        )
    }
}
