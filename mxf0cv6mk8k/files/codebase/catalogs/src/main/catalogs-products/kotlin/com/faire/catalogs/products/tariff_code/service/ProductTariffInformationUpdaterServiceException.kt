package com.faire.catalogs.products.tariff_code.service

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

/**
 * Exception thrown when there is an error updating the tariff information of a product.
 */
internal class ProductTariffInformationUpdaterServiceException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val debugMessage: String? = null,
    val adyenActionJson: String? = null,
) : ServiceException(), TypedServiceException<ProductTariffInformationUpdaterServiceException.Type> {

    /**
     * The type of error that occurred.
     */
    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        HS6_TARIFF_CODE_UPDATE_EXCEPTION,
    }
}
