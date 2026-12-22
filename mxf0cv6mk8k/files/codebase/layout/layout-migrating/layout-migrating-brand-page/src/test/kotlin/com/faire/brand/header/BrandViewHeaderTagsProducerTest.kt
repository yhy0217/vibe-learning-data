package com.faire.brand.header

import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FakeSettings
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderTagsProducerTest {
    private val settings = FakeSettings.create(definitions = setOf(CoreShipmentSetting))
    private val brandViewHeaderTagsProducer = BrandViewHeaderTagsProducer(settings)

    @BeforeEach
    fun setUp() {
        settings.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, false)
    }

    @Test
    fun `tags are returned in the correct order`() {
        val tags = getHeaderTags(
            newLabel = "New on Faire",
            ddpLabel = "Delivered Duties Paid",
            insiderLabel = "Insider",
            faireSourceLabel = "Faire Source",
            exclusivityLabel = "Exclusivity",
            samplesLabel = "Samples",
            showroomLabel = "Showroom",
            guaranteedFreeShippingLabel = "Free shipping over $200",
        )

        assertThat(tags).containsExactly(
            "New on Faire",
            "Delivered Duties Paid",
            "Insider",
            "Faire Source",
            "Exclusivity",
            "Samples",
            "Showroom",
        )
    }

    @Test
    fun `insider has higher priority than guaranteed free shipping`() {
        assertThat(getHeaderTags(insiderLabel = "Insider", guaranteedFreeShippingLabel = "Free shipping over $200"))
            .containsExactly("Insider")

        assertThat(getHeaderTags(insiderLabel = null, guaranteedFreeShippingLabel = "Free shipping over $200"))
            .containsExactly("Free shipping over $200")

        assertThat(getHeaderTags(insiderLabel = null, guaranteedFreeShippingLabel = null)).isEmpty()
    }

    @Test
    fun `emits both insider and guaranteed free shipping tags when exclude GFS is on`() {
        settings.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, true)

        assertThat(getHeaderTags(insiderLabel = "Insider", guaranteedFreeShippingLabel = "Free shipping over $200"))
            .containsExactly("Insider", "Free shipping over $200")
    }

    private fun getHeaderTags(
        newLabel: String? = null,
        ddpLabel: String? = null,
        insiderLabel: String? = null,
        faireSourceLabel: String? = null,
        exclusivityLabel: String? = null,
        samplesLabel: String? = null,
        showroomLabel: String? = null,
        guaranteedFreeShippingLabel: String? = null,
    ): List<String?> {
        return brandViewHeaderTagsProducer.produce(
            newTag = newLabel?.let { HeaderTag(label = it) },
            insiderTag = insiderLabel?.let { HeaderTag(label = it) },
            guaranteedFreeShippingTag = guaranteedFreeShippingLabel?.let { HeaderTag(label = it) },
            ddpTag = ddpLabel?.let { HeaderTag(label = it) },
            faireSourceTag = faireSourceLabel?.let { HeaderTag(label = it) },
            exclusivityTag = exclusivityLabel?.let { HeaderTag(label = it) },
            samplesTag = samplesLabel?.let { HeaderTag(label = it) },
            showroomTag = showroomLabel?.let { HeaderTag(label = it) },
        ).map { it.label }
    }
}
