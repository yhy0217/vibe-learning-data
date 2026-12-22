package com.faire.catalogs.pricing_parity.ingestion.service

internal interface MsrpViolationFields {
    fun string(name: String): String?
    fun int(name: String): Int?
    fun boolean(name: String): Boolean?
}
