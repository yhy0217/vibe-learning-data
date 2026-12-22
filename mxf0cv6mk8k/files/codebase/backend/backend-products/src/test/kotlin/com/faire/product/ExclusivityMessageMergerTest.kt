package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_PROMO_BANNER
import com.faire.proto.data.InformationMessage.Type.FAIRE_SOURCE_BANNER
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.VOLUME_PRICING
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ExclusivityMessageMergerTest {
    private val volumePricing = message(VOLUME_PRICING)
    private val insider = message(INSIDER_UPSELL)
    private val faireSource = message(FAIRE_SOURCE_BANNER)
    private val brandPromo = message(BRAND_PROMO)
    private val guaranteedFreeShipping = message(GUARANTEED_FREE_SHIPPING_THRESHOLD)
    private val exclusivity = message(EXCLUSIVITY_PROMO_BANNER)

    @Test
    fun `inserts after the full leading banner group`() {
        val merged = merge(listOf(volumePricing, insider, faireSource, brandPromo, guaranteedFreeShipping))

        assertThat(merged)
            .containsExactly(volumePricing, insider, faireSource, exclusivity, brandPromo, guaranteedFreeShipping)
    }

    @Test
    fun `inserts after whichever leading banners are present`() {
        val merged = merge(listOf(insider, brandPromo))

        assertThat(merged).containsExactly(insider, exclusivity, brandPromo)
    }

    @Test
    fun `inserts first when no leading banner is present`() {
        val merged = merge(listOf(brandPromo, guaranteedFreeShipping))

        assertThat(merged).containsExactly(exclusivity, brandPromo, guaranteedFreeShipping)
    }

    @Test
    fun `appends when the assembly is only leading banners`() {
        val merged = merge(listOf(volumePricing, insider, faireSource))

        assertThat(merged).containsExactly(volumePricing, insider, faireSource, exclusivity)
    }

    @Test
    fun `inserts into an empty assembly`() {
        val merged = merge(listOf())

        assertThat(merged).containsExactly(exclusivity)
    }

    @Test
    fun `counts every insider banner type as part of the leading group`() {
        val merged = merge(listOf(message(INSIDER_UNDER_THRESHOLD), brandPromo))

        assertThat(merged).containsExactly(message(INSIDER_UNDER_THRESHOLD), exclusivity, brandPromo)
    }

    @Test
    fun `only counts leading banners, not later ones of the same type`() {
        val merged = merge(listOf(brandPromo, faireSource))

        assertThat(merged).containsExactly(exclusivity, brandPromo, faireSource)
    }

    @Test
    fun `returns the assembly unchanged when the slot is closed`() {
        val messages = listOf(insider, brandPromo)

        val merged = ExclusivityMessageMerger.merge(
            assembly = ProductPromoMessagesAssembly(messages, exclusivitySlotOpen = false),
            exclusivityPromoMessage = exclusivity,
        )

        assertThat(merged).isEqualTo(messages)
    }

    @Test
    fun `returns the assembly unchanged when there is no exclusivity message`() {
        val messages = listOf(insider, brandPromo)

        val merged = ExclusivityMessageMerger.merge(
            assembly = ProductPromoMessagesAssembly(messages, exclusivitySlotOpen = true),
            exclusivityPromoMessage = null,
        )

        assertThat(merged).isEqualTo(messages)
    }

    private fun merge(messages: List<InformationMessage>): List<InformationMessage> =
        ExclusivityMessageMerger.merge(
            assembly = ProductPromoMessagesAssembly(messages, exclusivitySlotOpen = true),
            exclusivityPromoMessage = exclusivity,
        )

    private fun message(type: InformationMessage.Type): InformationMessage =
        InformationMessage(type = type, text = type.name)
}
