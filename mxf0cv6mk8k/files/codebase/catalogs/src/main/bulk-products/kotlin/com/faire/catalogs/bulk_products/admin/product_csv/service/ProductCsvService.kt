package com.faire.catalogs.bulk_products.admin.product_csv.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.csv.CsvKey
import com.faire.proto.data.ProductCsvImportJobStatus
import com.faire.proto.data.ProductCsvUploadSummary
import java.io.InputStream
import java.io.OutputStream

interface ProductCsvService {
    fun getImportStatus(csvKey: CsvKey): ProductCsvImportJobStatus

    fun createProductsFromUploadedCsv(
        authorizedUserToken: Token<USER>,
        brandToken: Token<BRAND>,
        csvKey: CsvKey,
    )

    fun writeProductCsv(
        brandToken: Token<BRAND>,
        out: OutputStream,
    )

    fun uploadProductCsv(
        brandToken: Token<BRAND>,
        csvStream: InputStream,
    ): ProductCsvUploadSummary
}
