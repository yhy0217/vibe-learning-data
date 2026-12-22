package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridPageSizeProducerTest {
    private val producer = BrandPageGridPageSizeProducer()
    private val pageTemplates = BrandPageGridPageTemplates()

    @Test
    @Requirement("BPIS-2")
    fun `clamps requested page size above max down to max`() {
        assertThat(producer.produces(pageTemplates = pageTemplates, requestedPageSize = 100L)).isEqualTo(60L)
    }

    @Test
    @Requirement("BPIS-2")
    fun `preserves requested page size below max`() {
        assertThat(producer.produces(pageTemplates = pageTemplates, requestedPageSize = 24L)).isEqualTo(24L)
    }

    @Test
    @Requirement("BPIS-2")
    fun `falls back to max when requested page size is null`() {
        assertThat(producer.produces(pageTemplates = pageTemplates, requestedPageSize = null)).isEqualTo(60L)
    }

    @Test
    @Requirement("BPIS-2")
    fun `preserves requested page size exactly at max`() {
        assertThat(producer.produces(pageTemplates = pageTemplates, requestedPageSize = 60L)).isEqualTo(60L)
    }

    @Test
    @Requirement("BPIS-2")
    fun `falls back to max when requested page size is zero or negative`() {
        assertThat(producer.produces(pageTemplates = pageTemplates, requestedPageSize = 0L)).isEqualTo(60L)
        assertThat(producer.produces(pageTemplates = pageTemplates, requestedPageSize = -1L)).isEqualTo(60L)
    }
}
