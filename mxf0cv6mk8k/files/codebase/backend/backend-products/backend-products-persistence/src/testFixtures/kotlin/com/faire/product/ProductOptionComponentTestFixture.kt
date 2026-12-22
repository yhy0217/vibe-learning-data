package com.faire.product

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductOptionEvent.ExtraDataForCatalogSync
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.images.DbImage
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements
import org.joda.time.DateTime

object ProductOptionComponentTestFixture {

    fun create(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        token: Token<PRODUCT_OPTION> = Token.generate(),
        name: String = "Default Option",
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        state: Product.State = Product.State.FOR_SALE,
        globalTradeItemNumber: GlobalTradeItemNumber? = null,
        brandCode: String? = null,
        physicalMeasurements: Measurements = Measurements(),
        productVariations: List<ProductOptionEvent.ProductVariation> = listOf(),
        createdAt: DateTime = FAIRE_EPOCH,
        images: List<Image> = listOf(),
        prices: List<ProductOption.Price> = listOf(),
    ): DbBackendProductOption {
        val savedImages = images.map { image ->
            val dbImage = DbImage.Factory().create(
                session = session,
                image = image,
                ownerUserToken = null,
                sequence = image.sequence,
            )
            image.copy(token = dbImage.token.id)
        }

        val event = ProductOptionEvent(
            token = token,
            version = 1L,
            lifecycleState = lifecycleState,
            state = state,
            productToken = productToken,
            brandCode = brandCode,
            globalTradeItemNumber = globalTradeItemNumber,
            prices = prices,
            name = name,
            brandToken = brandToken,
            productVariations = productVariations,
            images = savedImages,
            extraDataForCatalogSync = ExtraDataForCatalogSync(
                physicalMeasurements = physicalMeasurements,
                createdAt = createdAt,
                brandAvailability = Product.BrandAvailability.IN_STOCK,
            ),
        )

        val option = DbBackendProductOption()
        option.initialize(session, event)
        option.sync(event)
        session.save(option)
        option.syncChildEntities(session, event)
        return option
    }
}
