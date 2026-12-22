package com.faire.catalogs.bulk_products.common.service

interface FileNameGenerator {
    fun withRandomSuffix(prefix: String, suffix: String): String
}
