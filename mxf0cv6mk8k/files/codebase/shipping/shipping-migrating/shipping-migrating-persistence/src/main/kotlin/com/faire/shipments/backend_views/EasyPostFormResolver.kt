package com.faire.shipments.backend_views

import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostForm

private const val COMMERCIAL_INVOICE_FORM_TYPE = "commercial_invoice"

object EasyPostFormResolver {
    fun resolveEasyPostForms(forms: EasyPostFormList?, customsInfo: EasyPostCustomsInfo?): List<EasyPostForm> =
        if (customsInfo != null) {
            forms?.forms ?: listOf()
        } else {
            forms?.forms?.filter { it.form_type != COMMERCIAL_INVOICE_FORM_TYPE } ?: listOf()
        }

    fun resolveCommercialInvoiceUrl(forms: EasyPostFormList?, customsInfo: EasyPostCustomsInfo?): String? {
        return resolveEasyPostForms(forms, customsInfo)
            .firstOrNull { it.form_type == COMMERCIAL_INVOICE_FORM_TYPE }
            ?.form_url
    }
}
