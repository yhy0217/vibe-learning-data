package com.faire.catalogs.localization.backfill

import com.faire.catalogs.localization.backfill.EagerProductTranslationsBackfill.Params
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.Translation.State.DIRTY
import com.faire.localization.Translation.State.PENDING
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
internal class EagerProductTranslationsBackfillParamsTest {
    @Test
    fun `re-translation is off unless a state is given`() {
        assertThat(Params().stuckNameTranslationState).isNull()
        assertThat(Params(reTranslateStuckNamesInState = "   ").stuckNameTranslationState).isNull()
    }

    @Test
    fun `a state name is parsed`() {
        assertThat(Params(reTranslateStuckNamesInState = "PENDING").stuckNameTranslationState).isEqualTo(PENDING)
        assertThat(Params(reTranslateStuckNamesInState = "DIRTY").stuckNameTranslationState).isEqualTo(DIRTY)
    }

    @Test
    fun `an unknown state is rejected`() {
        assertThatThrownBy { Params(reTranslateStuckNamesInState = "NOT_A_STATE") }
            .isInstanceOf(IllegalArgumentException::class.java)
    }
}
