package com.faire.backfila.client

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.internal.BackfillOperatorTest
import com.faire.core.common.NeverNotify
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BACKFILA)
internal class BackfillModuleTest {
    @Test
    fun `backfill with NeverNotify can be installed`() {
        assertThatNoException().isThrownBy {
            BackfillModule.create<BackfillWithNeverNotifyAnnotation>()
        }
    }

    @Test
    fun `backfill with NotifyAfter can be installed`() {
        assertThatNoException().isThrownBy {
            BackfillModule.create<BackfillWithNotifyAfterAnnotation>()
        }
    }

    @Test
    fun `backfill without NeverNotify or NotifyAfter can not be installed`() {
        assertThatThrownBy {
            BackfillModule.create<BackfillWithoutNotifyAnnoation>()
        }.hasMessage("BackfillWithoutNotifyAnnoation must be annotated with @NotifyAfter or @NeverNotify")
    }

    @Test
    fun `backfill without ProductArea can not be installed`() {
        assertThatThrownBy {
            BackfillModule.create<BackfillWithoutProductAreaAnnotation>()
        }.hasMessage("BackfillWithoutProductAreaAnnotation must be annotated with @TagProductArea")
    }

    @Test
    fun `backfill with incorrect NotifyAfter date can not be installed`() {
        assertThatThrownBy {
            BackfillModule.create<BackfillWithNotifyAfterWithIncorrectDateFormat>()
        }.hasMessage("BackfillWithNotifyAfterWithIncorrectDateFormat @NotifyAfter date must have yyyy-MM-dd format")
        assertThatThrownBy {
            BackfillModule.create<BackfillWithNotifyAfterWithIncorrectDate>()
        }.hasMessage("BackfillWithNotifyAfterWithIncorrectDate @NotifyAfter date must have yyyy-MM-dd format")
    }

    @TagProductArea(ProductArea.JOBS)
    @NeverNotify
    class BackfillWithNeverNotifyAnnotation @Inject constructor() : BackfillOperatorTest.BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf()
    }

    @TagProductArea(ProductArea.JOBS)
    @NotifyAfter("2022-07-04")
    class BackfillWithNotifyAfterAnnotation @Inject constructor() : BackfillOperatorTest.BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf()
    }

    @TagProductArea(ProductArea.JOBS)
    @NotifyAfter("2022-70-40")
    class BackfillWithNotifyAfterWithIncorrectDateFormat @Inject constructor() :
        BackfillOperatorTest.BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf()
    }

    @TagProductArea(ProductArea.JOBS)
    @NotifyAfter("2022-09-31")
    class BackfillWithNotifyAfterWithIncorrectDate @Inject constructor() :
        BackfillOperatorTest.BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf()
    }

    @TagProductArea(ProductArea.JOBS)
    class BackfillWithoutNotifyAnnoation @Inject constructor() : BackfillOperatorTest.BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf()
    }

    class BackfillWithoutProductAreaAnnotation @Inject constructor() : BackfillOperatorTest.BaseBackfill<NoParameters>() {
        override val parameterList: List<BackfillParameter> = listOf()
    }
}
