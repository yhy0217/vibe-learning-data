package com.faire.shipments.service

import com.ibm.icu.text.Transliterator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealTransliterationService @Inject internal constructor() : TransliterationService {
    private val transliteratorId = "Any-Latin; Latin-Ascii"
    private val transliterator: Transliterator = Transliterator.getInstance(transliteratorId)

    override fun maybeTransliterateIntoAscii(input: String): String {
        return if (input.hasNonAsciiChars()) {
            transliterator.transliterate(input)
        } else {
            input
        }
    }

    private fun String.hasNonAsciiChars(): Boolean {
        return this.any { it.code > 127 }
    }
}
