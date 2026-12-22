package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

internal class FailedImageUploadException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val fieldName: String? = null,
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<FailedImageUploadException.Type> {

    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        CANNOT_UPLOAD_IMAGE,
    }
}
