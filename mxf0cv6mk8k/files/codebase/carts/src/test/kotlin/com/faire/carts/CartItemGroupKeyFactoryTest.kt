package com.faire.carts

import com.faire.carts.CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820
import com.faire.carts.persistence.StyleKeyCandidateQueries
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartItemGroupKeyFactoryTest {
    private val small = Token.generate<PRODUCT_OPTION>()
    private val medium = Token.generate<PRODUCT_OPTION>()
    private val otherStyle = Token.generate<PRODUCT_OPTION>()

    private val sessionData = mockk<SessionData>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>()
    private val cartsCartProductLoader = mockk<CartsCartProductLoader>()
    private val session = mockk<ReadSession>()

    private val factory = CartItemGroupKeyFactory(
        cartsCartProductLoader = cartsCartProductLoader,
        sessionDataProvider = sessionDataProvider,
        settings = settings,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(StyleKeyCandidateQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(StyleKeyCandidateQueries)
    }

    @Test
    fun `every size of a style shares one key, and a different style gets its own`() {
        enabled(true)
        candidates(
            small to "Color=Red",
            medium to "Color=Red",
            otherStyle to "Color=Blue",
        )

        val keys = resolve(small to "Red", medium to "Red", otherStyle to "Blue")

        // Asserted against the derived value, not just against each other: the legacy names alone would
        // group these identically, so an equality-only assertion would pass with the switch off.
        assertThat(keys[small]).isEqualTo("Color=Red")
        assertThat(keys[medium]).isEqualTo("Color=Red")
        assertThat(keys[otherStyle]).isEqualTo("Color=Blue")
    }

    @Test
    fun `switch off hands back exactly what the caller grouped on before`() {
        enabled(false)

        val keys = resolve(small to "Rouge", medium to "Rouge", otherStyle to "Bleu")

        assertThat(keys).isEqualTo(mapOf(small to "Rouge", medium to "Rouge", otherStyle to "Bleu"))
    }

    @Test
    fun `switch off reads no candidates at all, so the off path costs nothing`() {
        enabled(false)
        every { cartsCartProductLoader.getStyleKeyCandidates(any()) } throws
            AssertionError("candidates must not be read while the switch is off")

        assertThat(resolve(small to "Rouge")[small]).isEqualTo("Rouge")
    }

    @Test
    fun `no session resolves off, which keeps jobs and backfills on the style name they had`() {
        every { sessionDataProvider.get() } returns null

        val keys = resolve(small to "Rouge")

        assertThat(keys[small]).isEqualTo("Rouge")
    }

    @Test
    fun `an option with no candidate gets a null key rather than its legacy name`() {
        enabled(true)
        candidates(small to "Color=Red")

        val keys = resolve(small to "Red", medium to "Blue")

        assertThat(keys[small]).isEqualTo("Color=Red")
        assertThat(keys[medium]).isNull()
    }

    @Test
    fun `an option whose only variation is a size gets a null key shared with its siblings`() {
        enabled(true)
        candidates(small to null, medium to null)

        val keys = resolve(small to "One Size", medium to "One Size")

        assertThat(keys[small]).isNull()
        assertThat(keys[medium]).isNull()
    }

    @Test
    fun `the session path derives the same keys as retrieval, read straight from the session`() {
        enabled(true)
        sessionCandidates(small to "Color=Red", medium to "Color=Red", otherStyle to "Color=Blue")

        val keys = resolveFromSession(small to "Red", medium to "Red", otherStyle to "Blue")

        assertThat(keys[small]).isEqualTo("Color=Red")
        assertThat(keys[medium]).isEqualTo("Color=Red")
        assertThat(keys[otherStyle]).isEqualTo("Color=Blue")
    }

    @Test
    fun `switch off leaves the session path on the legacy names and reads no candidates`() {
        enabled(false)
        every { StyleKeyCandidateQueries.getByProductOptionTokens(any(), any()) } throws
            AssertionError("candidates must not be read while the switch is off")

        val keys = resolveFromSession(small to "Rouge", medium to "Rouge")

        assertThat(keys).isEqualTo(mapOf(small to "Rouge", medium to "Rouge"))
    }

    @Test
    fun `an option with no candidate gets a null key on the session path too`() {
        enabled(true)
        sessionCandidates(small to "Color=Red")

        val keys = resolveFromSession(small to "Red", medium to "Blue")

        assertThat(keys[small]).isEqualTo("Color=Red")
        assertThat(keys[medium]).isNull()
    }

    private fun resolve(
        vararg legacyStyleNames: Pair<Token<PRODUCT_OPTION>, String?>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        return factory.styleKeysForRetrieval(legacyStyleNamesByProductOptionToken = legacyStyleNames.toMap())
    }

    private fun resolveFromSession(
        vararg legacyStyleNames: Pair<Token<PRODUCT_OPTION>, String?>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        return factory.styleKeysFromSession(
            session = session,
            legacyStyleNamesByProductOptionToken = legacyStyleNames.toMap(),
        )
    }

    private fun candidates(vararg entries: Pair<Token<PRODUCT_OPTION>, String?>) {
        val byToken = entries.toMap().mapValues { StyleKeyCandidate(styleKey = it.value) }
        every { cartsCartProductLoader.getStyleKeyCandidates(any()) } answers {
            val requested = firstArg<Set<Token<PRODUCT_OPTION>>>()
            byToken.filterKeys { it in requested }
        }
    }

    private fun sessionCandidates(vararg entries: Pair<Token<PRODUCT_OPTION>, String?>) {
        val byToken = entries.toMap().mapValues { StyleKeyCandidate(styleKey = it.value) }
        every { StyleKeyCandidateQueries.getByProductOptionTokens(any(), any()) } answers {
            val requested = secondArg<Set<Token<PRODUCT_OPTION>>>()
            byToken.filterKeys { it in requested }
        }
    }

    private fun enabled(enabled: Boolean) {
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, ENABLE_VARIATION_BASED_OPTION_STYLES_260820) } returns enabled
    }
}
