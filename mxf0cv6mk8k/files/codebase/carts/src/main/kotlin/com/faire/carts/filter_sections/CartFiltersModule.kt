package com.faire.carts.filter_sections

import com.faire.carts.filter_sections.aggregations.CartAggregator
import com.faire.carts.filter_sections.aggregations.CartCollaboratorsAggregator
import com.faire.carts.filter_sections.aggregations.OnSaleAggregator
import com.faire.carts.filter_sections.aggregations.SavedForLaterAggregator
import com.faire.carts.filter_sections.aggregations.SubmittedForReviewAggregator
import com.faire.carts.filter_sections.appliers.CartCollaboratorsFilterApplier
import com.faire.carts.filter_sections.appliers.FilterApplier
import com.faire.carts.filter_sections.appliers.OnSaleFilterApplier
import com.faire.carts.filter_sections.appliers.SavedForLaterFilterApplier
import com.faire.carts.filter_sections.appliers.SubmittedForReviewFilterApplier
import com.faire.carts.filter_sections.renderers.CartCollaboratorsFilterSectionRenderer
import com.faire.carts.filter_sections.renderers.FilterSectionRenderer
import com.faire.carts.filter_sections.renderers.OnSaleFilterSectionRenderer
import com.faire.carts.filter_sections.renderers.SavedForLaterFilterSectionRenderer
import com.faire.carts.filter_sections.renderers.SubmittedForReviewFilterSectionRenderer
import com.faire.core.misk.inject.KAbstractModule

internal object CartFiltersModule : KAbstractModule() {
    override fun configure() {
        bindSet<FilterSectionRenderer> {
            to<SavedForLaterFilterSectionRenderer>()
            to<SubmittedForReviewFilterSectionRenderer>()
            to<CartCollaboratorsFilterSectionRenderer>()
            to<OnSaleFilterSectionRenderer>()
        }

        bindSet<CartAggregator> {
            to<SavedForLaterAggregator>()
            to<CartCollaboratorsAggregator>()
            to<SubmittedForReviewAggregator>()
            to<OnSaleAggregator>()
        }

        bindSet<FilterApplier> {
            to<SavedForLaterFilterApplier>()
            to<SubmittedForReviewFilterApplier>()
            to<CartCollaboratorsFilterApplier>()
            to<OnSaleFilterApplier>()
        }
    }
}
