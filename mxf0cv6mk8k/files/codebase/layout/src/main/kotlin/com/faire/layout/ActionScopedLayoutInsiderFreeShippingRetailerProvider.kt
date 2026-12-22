package com.faire.layout

import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.retailers.toInsiderFreeShippingCheckerRetailer
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider
import java.util.Optional

@Singleton
internal class ActionScopedLayoutInsiderFreeShippingRetailerProvider @Inject constructor(
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) : ActionScopedProvider<Optional<CoreInsiderBenefitService.InsiderBenefitServiceRetailer>> {
    override fun get(): Optional<CoreInsiderBenefitService.InsiderBenefitServiceRetailer> {
        return Optional.ofNullable(layoutRetailerProvider.getIfInScope()?.toInsiderFreeShippingCheckerRetailer())
    }
}
