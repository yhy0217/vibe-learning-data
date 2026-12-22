package com.faire.layout.retailer_assistant

import com.faire.layout.machineTranslatedEnglishDescription
import com.faire.layout.machineTranslatedEnglishName
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.proto.data.LayoutProduct

internal object RetailerAssistantProductTextResolver {
    fun name(product: LayoutProduct, localizedData: LocalizedData?): String? {
        return localizedData?.name?.takeIf { it.isNotBlank() }
            ?: product.machineTranslatedEnglishName()?.takeIf { it.isNotBlank() }
    }

    fun description(product: LayoutProduct, localizedData: LocalizedData?): String? {
        return localizedData?.description?.takeIf { it.isNotBlank() }
            ?: product.machineTranslatedEnglishDescription()?.takeIf { it.isNotBlank() }
    }
}
