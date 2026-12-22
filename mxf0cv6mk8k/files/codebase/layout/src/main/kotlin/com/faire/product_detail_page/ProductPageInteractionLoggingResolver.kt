package com.faire.product_detail_page

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductPageInteractionLoggingResolver @Inject constructor(
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) {
    fun shouldRecordInteractionInLayout(): Boolean = requestInformationProvider.getIfInScope()?.isMobileApp == true
}
