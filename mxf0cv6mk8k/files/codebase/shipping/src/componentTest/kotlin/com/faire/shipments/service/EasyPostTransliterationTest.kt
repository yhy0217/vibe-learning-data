package com.faire.shipments.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class EasyPostTransliterationTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<TransliterationService>().to<RealTransliterationService>()
        }
    }

    @Inject
    private lateinit var transliterationService: TransliterationService

    @Test
    fun `greek is changed to ascii`() {
        val input = "Λεωφορος Αθηνων, 50, Αραδίππου, 7103, Cyprus"
        val expected = "Leophoros Athenon, 50, Aradippou, 7103, Cyprus"
        val standard = transliterationService.maybeTransliterateIntoAscii(input)
        assertThat(standard).isEqualTo(expected)
    }

    @Test
    fun `non-standard latin characters are changed to ascii`() {
        var input = "Rua João Pássaro, 1185 – Ap. 304"
        var expected = "Rua Joao Passaro, 1185 - Ap. 304"
        var standard = transliterationService.maybeTransliterateIntoAscii(input)
        assertThat(standard).isEqualTo(expected)

        input = "12 Rue de l'Église, Bâtiment A"
        expected = "12 Rue de l'Eglise, Batiment A"
        standard = transliterationService.maybeTransliterateIntoAscii(input)
        assertThat(standard).isEqualTo(expected)

        input = "Øvre Slottsgate 9B"
        expected = "Ovre Slottsgate 9B"
        standard = transliterationService.maybeTransliterateIntoAscii(input)
        assertThat(standard).isEqualTo(expected)
    }

    @Test
    fun `english isn't changed`() {
        val input = "Test this address, 30 lime road, Toronto"
        val standard = transliterationService.maybeTransliterateIntoAscii(input)
        assertThat(standard).isEqualTo(input)
    }
}
