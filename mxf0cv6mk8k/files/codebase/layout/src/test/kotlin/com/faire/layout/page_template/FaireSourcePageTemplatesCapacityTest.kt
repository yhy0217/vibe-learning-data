package com.faire.layout.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.EXPANDED_PAGE_SIZE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourcePageTemplatesCapacityTest {
    @Test
    fun `shop templates use the shared page size capacities`() {
        assertThat(FaireSourcePageTemplates().pageSize).isEqualTo(CONTROL_PAGE_SIZE)
        assertThat(FaireSourcePageTemplatesV2().pageSize).isEqualTo(EXPANDED_PAGE_SIZE)
    }
}
