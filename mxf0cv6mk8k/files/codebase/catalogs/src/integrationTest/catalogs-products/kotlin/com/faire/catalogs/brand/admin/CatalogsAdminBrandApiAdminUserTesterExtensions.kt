package com.faire.catalogs.brand.admin

import com.faire.catalogs.test.users.AdminUserTester
import com.faire.proto.data.CreateProductsFromUploadedCsvRequest
import com.faire.proto.data.ProductCsvUploadSummary
import java.io.InputStream

internal fun AdminUserTester.uploadProductCsv(brandToken: String, file: InputStream?): ProductCsvUploadSummary {
    TODO("FD-275085 brandToken=$brandToken file=$file")
}

internal fun AdminUserTester.createProductsFromUploadedCsv(
    brandToken: String,
    request: CreateProductsFromUploadedCsvRequest,
) {
    TODO("FD-275085 brandToken=$brandToken request=$request")
}
