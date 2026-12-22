package com.faire.search_suggestions.producers

import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.Action
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIImage
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchSuggestionPill
import com.faire.proto.data.SearchSuggestionPill.DismissSearchSuggestionRequest
import com.faire.proto.data.SearchSuggestionPill.PillVariant
import com.faire.proto.data.SlateImage
import com.faire.proto.data.TextStyleType

object SDUISearchSuggestionPillUtils {
    fun createPill(
        variant: PillVariant,
        thumbNailImageUrl: String?,
        text: String,
        navigationAction: NavigateAction,
        dismissRequest: DismissSearchSuggestionRequest?,
        eventId: String,
    ): SearchSuggestionPill {
        val pillText = SDUITextFactory.createSDUIText(
            content = text,
            type = TextStyleType.PARAGRAPH,
            maxLines = 1,
        )
        return createPill(
            variant = variant,
            thumbNailImageUrl = thumbNailImageUrl,
            text = pillText,
            navigationAction = navigationAction,
            dismissRequest = dismissRequest,
            eventId = eventId,
        )
    }

    fun createPill(
        variant: PillVariant,
        thumbNailImageUrl: String?,
        text: SDUIText,
        navigationAction: NavigateAction,
        dismissRequest: DismissSearchSuggestionRequest?,
        eventId: String,
    ): SearchSuggestionPill {
        return SearchSuggestionPill(
            variant = variant,
            image = thumbNailImageUrl?.let { url ->
                SDUIImage(
                    image = SlateImage(
                        url = url,
                    ),
                )
            },
            text = text,
            actions = listOf(
                Action(
                    navigationAction,
                ),
            ),
            dismissRequest = dismissRequest,
            eventId = eventId,
            eventPillType = getEventPillType(variant),
        )
    }

    private fun getEventPillType(variant: PillVariant): String {
        return when (variant) {
            PillVariant.PILL_VARIANT_UNKNOWN -> "unknown"
            PillVariant.RECENT_SEARCH -> "recent_searches"
            PillVariant.RECENT_BRAND -> "brands"
            PillVariant.TRENDING_SEARCH -> "trending_searches"
            PillVariant.SUGGESTED_SEARCH -> "suggested_terms"
            PillVariant.PRODUCT -> "products"
        }
    }
}
