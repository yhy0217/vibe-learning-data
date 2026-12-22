package com.faire.search_suggestions.producers.typeahead

import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.SearchSuggestionItemMetadata
import com.faire.proto.data.TextStyleType

internal object SuggestionSubtitleMetadataFactory {
    /** [heterogeneous] inlines the subtitle on desktop. */
    fun create(subtitle: String, heterogeneous: Boolean): SearchSuggestionItemMetadata {
        return SearchSuggestionItemMetadata(
            subtitle = SDUITextFactory.createSDUIText(
                content = subtitle,
                type = TextStyleType.LABEL,
                color = ColorTokenKey.CORE_TEXT_SECONDARY,
                maxLines = 1,
            ),
            inlineSubtitleOnDesktop = if (heterogeneous) true else null,
        )
    }
}
