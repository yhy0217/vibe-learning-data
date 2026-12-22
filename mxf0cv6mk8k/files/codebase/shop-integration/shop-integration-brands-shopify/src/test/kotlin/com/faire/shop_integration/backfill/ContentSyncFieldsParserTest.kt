package com.faire.shop_integration.backfill

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField.DESCRIPTION
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField.NAME
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ContentSyncFieldsParserTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = ["", "  ", " , "])
    fun `returns null when no fields are given`(rawFields: String?) {
        assertThat(ContentSyncFieldsParser.parseContentSyncFields(rawFields)).isNull()
    }

    @Test
    fun `parses fields ignoring case and surrounding spaces`() {
        assertThat(ContentSyncFieldsParser.parseContentSyncFields(" name , Description ")).containsExactlyInAnyOrder(NAME, DESCRIPTION)
    }

    @Test
    fun `rejects an unknown field`() {
        assertThatThrownBy { ContentSyncFieldsParser.parseContentSyncFields("NAME,NAMES") }
            .isIllegalArgumentException("Unknown content sync field: NAMES")
    }
}
