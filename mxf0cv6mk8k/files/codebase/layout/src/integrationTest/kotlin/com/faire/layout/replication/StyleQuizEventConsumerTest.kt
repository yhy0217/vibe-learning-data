package com.faire.layout.replication

import com.faire.common.TokenType.STYLE_QUIZ
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbStyleQuiz
import com.faire.persistence.Transactor
import com.faire.retailers.StyleQuizEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class StyleQuizEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    val token = "sq_0001".toToken<STYLE_QUIZ>()

    fun makeEvent(forDefaultStore: Boolean): StyleQuizEvent {
        return StyleQuizEvent(
            version = 1L,
            token = token,
            retailerToken = "r_0002".toToken(),
            started = true,
            storeType = "Big Box",
            isForDefaultStore = forDefaultStore,
            gptCuratedStoreType = null,
            apparelAnswers = mapOf(),
            categories = listOf(),
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
    }

    @Test
    fun `non-default store quizzes are ignored`() {
        eventBus.simulatePublish(makeEvent(false))
        transactor.callPrimaryReadOnly { session ->
            assertThat(session.existsWithToken(DbStyleQuiz::class.java, token)).isFalse()
        }
    }

    @Test
    fun `events are consumed`() {
        val event = makeEvent(true)

        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            with(session.getByToken(DbStyleQuiz::class, token)!!) {
                assertThat(started).isTrue()
                assertThat(storeType).isEqualTo("Big Box")
                assertThat(sourceUpdatedAt).isEqualTo(clock.currentDateTime())
            }
        }

        val later = clock.currentDateTime().plusHours(2)
        eventBus.simulatePublish(
            event.copy(
                started = false,
                storeType = null,
                updatedAt = later,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(session.getByToken(DbStyleQuiz::class, token)!!) {
                assertThat(started).isFalse()
                assertThat(storeType).isNull()
                assertThat(sourceUpdatedAt).isEqualTo(later)
            }
        }
    }
}
