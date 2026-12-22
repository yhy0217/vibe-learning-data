package com.faire.catalogs.products.certifications

import com.faire.catalogs.products.certifications.endpoint.BulkUSMCAProductCertificationAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.products.BulkUSMCACertificationResponse

fun BrandUserTester.applyBulkUSMCACertification(brandToken: Token<BRAND>):
    BulkUSMCACertificationResponse {
    return action<BulkUSMCAProductCertificationAction>().applyBulkUSMCACertification(brandToken.id)
}
