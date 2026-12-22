package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class BrandMetadataGateTest {

    private val settings = mockk<Settings>(relaxed = true)
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    @ParameterizedTest
    @CsvSource(
        "false, false, false",
        "true, false, true",
        "false, true, true",
        "true, true, true",
    )
    fun `is enabled when the metadata setting or heterogeneous ranking is on`(
        metadataOnly: Boolean,
        heterogeneous: Boolean,
        expected: Boolean,
    ) {
        every { settings.get(sessionData, SEARCH_SUGGESTIONS_BRAND_METADATA_260831) } returns metadataOnly
        every { settings.get(sessionData, TYPEAHEAD_HETEROGENEOUS_RANKING_261116) } returns heterogeneous

        assertThat(BrandMetadataGate.isEnabled(settings, sessionData, recordAssignment = false)).isEqualTo(expected)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `is enabled when the metadata setting is on, while recording assignment`(metadataOnly: Boolean) {
        every {
            settings.getAndRecordAssignment(sessionData, SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns metadataOnly
        every { settings.get(sessionData, TYPEAHEAD_HETEROGENEOUS_RANKING_261116) } returns false

        assertThat(BrandMetadataGate.isEnabled(settings, sessionData, recordAssignment = true)).isEqualTo(metadataOnly)
    }

    /** Heterogeneous ranking users get metadata regardless, so recording here would misattribute it. */
    @Test
    fun `does not record metadata experiment assignment when heterogeneous ranking is already on`() {
        every { settings.get(sessionData, TYPEAHEAD_HETEROGENEOUS_RANKING_261116) } returns true
        every {
            settings.getAndRecordAssignment(sessionData, SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } throws AssertionError("must not record assignment when heterogeneous ranking already enables metadata")

        assertThat(BrandMetadataGate.isEnabled(settings, sessionData, recordAssignment = true)).isTrue()
    }
}
