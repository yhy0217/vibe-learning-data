package com.faire.search_suggestions.producers

import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.search_suggestions.producers.RecentQueryTermsProducer.RecentQueryTermsComponent
import com.faire.search_suggestions.producers.RecentlyViewedBrandsProducer.RecentViewedBrandsComponent
import com.faire.search_suggestions.withInferredReferrer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class MobileRecentItemsProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        @RecentQueryTermsComponent recentQueryTermsComponent: SearchSuggestionsComponent?,
        @RecentViewedBrandsComponent recentViewedBrandsComponent: SearchSuggestionsComponent?,
    ): SearchSuggestionsComponent? {
        // If both components are null, return null
        if (recentQueryTermsComponent == null && recentViewedBrandsComponent == null) {
            return null
        }

        // Create a merged component with both recent searches and brands
        return SearchSuggestionsComponent(
            title = SDUITextFactory.createSDUIText(
                content = stringTranslator.get("search_suggestions.empty_page.recent"),
                type = TextStyleType.PARAGRAPH,
                decorators = listOf(TextDecorator.EMPHASIS),
                textJustification = TextJustification.START,
            ),
            pills = buildList {
                // Add up to 3 recent searches first
                recentQueryTermsComponent?.pills?.take(3)?.let { addAll(it) }

                // Calculate remaining slots for brands
                val remainingSlots = 5 - size
                if (remainingSlots > 0) {
                    // Add remaining slots from brands
                    recentViewedBrandsComponent?.pills?.take(remainingSlots)?.let { addAll(it) }
                }
            }.withInferredReferrer(),
            responsivePillsConfig = ResponsiveInt(
                mobileAndAbove = 5, // Show max 5 items on mobile
                tabletAndAbove = 5, // Show max 5 items on tablet
            ),
            variant = SearchSuggestionsComponent.SearchSuggestionVariant.COLUMN,
        )
    }

    /**
     * Denotes whether or not a value is produced for a [MobileRecentItemsComponent]
     */
    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class MobileRecentItemsComponent
}
