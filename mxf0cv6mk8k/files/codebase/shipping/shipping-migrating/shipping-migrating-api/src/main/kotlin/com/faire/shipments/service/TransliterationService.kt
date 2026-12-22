package com.faire.shipments.service

interface TransliterationService {
    fun maybeTransliterateIntoAscii(input: String): String
}
