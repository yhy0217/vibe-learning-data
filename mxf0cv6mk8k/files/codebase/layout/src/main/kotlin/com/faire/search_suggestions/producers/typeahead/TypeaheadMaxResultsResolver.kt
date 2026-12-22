package com.faire.search_suggestions.producers.typeahead

import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.proto.data.LayoutElement.Platform
import com.faire.settings.Settings
import com.faire.settings.definitions.ConfigurationSetting

internal object TypeaheadMaxResultsResolver {
    fun mobile(settings: Settings, isHeterogeneous: Boolean): Int {
        return resolve(
            settings = settings,
            isHeterogeneous = isHeterogeneous,
            legacy = SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE,
            hetero = SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE,
        )
    }

    fun web(settings: Settings, isHeterogeneous: Boolean): Int {
        return resolve(
            settings = settings,
            isHeterogeneous = isHeterogeneous,
            legacy = SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB,
            hetero = SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB,
        )
    }

    fun forPlatform(settings: Settings, platform: Platform, isHeterogeneous: Boolean): Int {
        return when (platform) {
            Platform.APP -> mobile(settings, isHeterogeneous)
            Platform.WEB, Platform.WEB_MOBILE, Platform.WEB_DESKTOP, Platform.PLATFORM_UNKNOWN ->
                web(settings, isHeterogeneous)
        }
    }

    private fun resolve(
        settings: Settings,
        isHeterogeneous: Boolean,
        legacy: ConfigurationSetting<Int, Unit>,
        hetero: ConfigurationSetting<Int, Unit>,
    ): Int {
        return settings.get(if (isHeterogeneous) hetero else legacy)
    }
}
