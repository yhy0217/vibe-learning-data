package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbLayoutElementRefreshV2
import com.faire.persistence.Transactor
import com.faire.proto.data.LayoutElement.DisplayPage
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutElementRefreshEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var consumer: LayoutElementRefreshEventConsumer

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `test consume single event`() {
        val identifier = "test-identifier"
        val displayPage = DisplayPage.HOMEPAGE
        val region = "eu-west-1"
        val refreshTime = clock.currentDateTime()

        val event = LayoutElementRefreshEvent(
            identifier = identifier,
            displayPage = displayPage,
            region = region,
            lastRefresh = refreshTime,
        )

        // Consume the event
        consumer.consumeBatch(listOf(event))

        // Verify the data was written to the database
        val storedRefresh = transactor.callPrimaryReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, identifier, displayPage, region)
        }

        assertThat(storedRefresh).isNotNull()
        assertThat(storedRefresh?.lastRefresh).isEqualTo(refreshTime)
    }

    @Test
    fun `test consume batch of events`() {
        val refreshTime = clock.currentDateTime()

        val events = listOf(
            LayoutElementRefreshEvent(
                identifier = "identifier-1",
                displayPage = DisplayPage.HOMEPAGE,
                region = "eu-west-1",
                lastRefresh = refreshTime,
            ),
            LayoutElementRefreshEvent(
                identifier = "identifier-2",
                displayPage = DisplayPage.CATEGORY_PAGE,
                region = "eu-west-1",
                lastRefresh = refreshTime,
            ),
            LayoutElementRefreshEvent(
                identifier = "identifier-3",
                displayPage = DisplayPage.HOMEPAGE,
                region = "us-east-1",
                lastRefresh = refreshTime,
            ),
        )

        // Consume the batch
        consumer.consumeBatch(events)

        // Verify all events were written (note: only unique identifier+displayPage combinations will be stored)
        transactor.callPrimaryReadOnly { session ->
            val storedRefresh1 = DbLayoutElementRefreshV2.get(session, "identifier-1", DisplayPage.HOMEPAGE, "eu-west-1")
            assertThat(storedRefresh1).isNotNull()
            assertThat(storedRefresh1?.lastRefresh).isEqualTo(refreshTime)

            val storedRefresh2 = DbLayoutElementRefreshV2.get(session, "identifier-2", DisplayPage.CATEGORY_PAGE, "eu-west-1")
            assertThat(storedRefresh2).isNotNull()
            assertThat(storedRefresh2?.lastRefresh).isEqualTo(refreshTime)

            val storedRefresh3 = DbLayoutElementRefreshV2.get(session, "identifier-3", DisplayPage.HOMEPAGE, "us-east-1")
            assertThat(storedRefresh3).isNotNull()
            assertThat(storedRefresh3?.lastRefresh).isEqualTo(refreshTime)
        }
    }

    @Test
    fun `test consume event updates existing record`() {
        val identifier = "test-identifier"
        val displayPage = DisplayPage.HOMEPAGE
        val region = "eu-west-1"

        // Create initial record
        val initialTime = clock.currentDateTime()
        transactor.callPrimary { session ->
            DbLayoutElementRefreshV2.updateOrCreate(
                session = session,
                identifier = identifier,
                displayPage = displayPage,
                region = region,
                lastRefresh = initialTime,
            )
        }

        // Consume event with updated time
        val updatedTime = clock.currentDateTime().plusHours(1)
        val event = LayoutElementRefreshEvent(
            identifier = identifier,
            displayPage = displayPage,
            region = region,
            lastRefresh = updatedTime,
        )
        consumer.consumeBatch(listOf(event))

        // Verify the record was updated
        val storedRefresh = transactor.callPrimaryReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, identifier, displayPage, region)
        }

        assertThat(storedRefresh).isNotNull()
        assertThat(storedRefresh?.lastRefresh).isEqualTo(updatedTime)
    }
}
