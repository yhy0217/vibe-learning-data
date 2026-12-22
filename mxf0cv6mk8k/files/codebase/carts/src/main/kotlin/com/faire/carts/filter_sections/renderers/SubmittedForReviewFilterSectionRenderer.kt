package com.faire.carts.filter_sections.renderers

import com.faire.carts.filter_sections.CartFilters
import com.faire.proto.data.FilterSection.FieldName.CART_SUBMITTED_FOR_REVIEW
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SubmittedForReviewFilterSectionRenderer @Inject constructor() : ToggleFilterSectionRenderer(
    displayNameKey = "cart_filters.filter_section.submitted_for_review",
    fieldName = CART_SUBMITTED_FOR_REVIEW,
    filterKeyPrefix = CartFilters.SUBMITTED_FOR_REVIEW_KEY_PREFIX,
)
