package com.faire.catalogs.bulk_products.annotated_workbook.service

internal sealed interface AnnotatedFileExport {
    class Generated(val bytes: ByteArray) : AnnotatedFileExport

    data object TooLarge : AnnotatedFileExport
}
