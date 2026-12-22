package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.proto.data.LayoutElement.Platform
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class TypeaheadMaxResultsResolverTest {

    private val settings = mockk<Settings> {
        every { get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE) } returns 13
        every { get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) } returns 15
        every { get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE) } returns 12
        every { get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB) } returns 12
    }

    @Test
    fun `mobile and web use the legacy setting off the XP and the hetero setting on it`() {
        assertThat(TypeaheadMaxResultsResolver.mobile(settings, isHeterogeneous = false)).isEqualTo(13)
        assertThat(TypeaheadMaxResultsResolver.web(settings, isHeterogeneous = false)).isEqualTo(15)
        assertThat(TypeaheadMaxResultsResolver.mobile(settings, isHeterogeneous = true)).isEqualTo(12)
        assertThat(TypeaheadMaxResultsResolver.web(settings, isHeterogeneous = true)).isEqualTo(12)
    }

    @ParameterizedTest
    @EnumSource(value = Platform::class, names = ["APP"], mode = EnumSource.Mode.EXCLUDE)
    fun `forPlatform routes every non-app platform to web`(platform: Platform) {
        assertThat(TypeaheadMaxResultsResolver.forPlatform(settings, platform, isHeterogeneous = false))
            .isEqualTo(15)
    }

    @Test
    fun `forPlatform routes APP to mobile`() {
        assertThat(TypeaheadMaxResultsResolver.forPlatform(settings, Platform.APP, isHeterogeneous = true))
            .isEqualTo(12)
    }
}
