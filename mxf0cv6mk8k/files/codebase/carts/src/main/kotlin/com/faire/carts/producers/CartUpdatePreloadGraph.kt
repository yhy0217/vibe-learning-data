package com.faire.carts.producers

import com.faire.core.localization.producers.LocaleKeyProducer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import jakarta.inject.Qualifier

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartUpdateExecutor
@Dependency(BrandFulfilledByFaireStatusProducer::class)
@Dependency(CartUpdateBrandTokensProducer::class)
@Dependency(CartUpdateCustomizationDataProducer::class)
@Dependency(CartUpdatePlatformRestrictionsProducer::class)
@Dependency(CartUpdatePreLockCartProducer::class)
@Dependency(CartUpdatePreLockContextProducer::class)
@Dependency(CartUpdatePreLockItemsProducer::class)
@Dependency(CartUpdatePreloadedInputsProducer::class)
@Dependency(CartUpdatePreorderRestrictionsProducer::class)
@Dependency(CartUpdatePrepackDataProducer::class)
@Dependency(CartUpdatePrepackRatiosProducer::class)
@Dependency(CartUpdateProductDataProducer::class)
@Dependency(CartUpdateRequestBrandCartsProducer::class)
@Dependency(CartUpdateRequestItemsProducer::class)
@Dependency(CartUpdateRequestShipDatesProducer::class)
@Dependency(CartUpdateRequestedPrepacksProducer::class)
@Dependency(CartUpdateRequiredCustomizationsProducer::class)
@Dependency(LocaleKeyProducer::class, CurrentUser::class)
internal interface CartUpdatePreloadGraph : Producer {
    @Produces
    fun produces(request: CartUpdateRequest): CartUpdatePreloadedInputs
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class CartUpdateExecutor
