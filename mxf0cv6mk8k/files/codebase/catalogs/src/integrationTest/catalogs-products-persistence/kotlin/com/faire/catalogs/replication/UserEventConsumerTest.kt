package com.faire.catalogs.replication

import com.faire.brand.createAdminUser
import com.faire.brand.updateUser
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.User.Type.ADMIN
import com.faire.proto.data.User.Type.BRAND_USER
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class UserEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Test
    fun `upserting users works correctly`() {
        val brandEvent = brandBuilderProvider.get().build()
        val userToken = brandEvent.ownerUserToken!!

        transactor.callPrimaryReadOnly { session ->
            val dbUser = BrandQueries.findByToken(session, brandEvent.token).owner!!
            assertThat(dbUser.active).isTrue()
            assertThat(dbUser.localeKey).isEqualTo(LocaleKey.ENGLISH)
            assertThat(dbUser.type).isEqualTo(BRAND_USER)
        }

        serviceEventFixture.updateUser(userToken) { userEvent ->
            userEvent.copy(
                localeKey = LocaleKey.DANISH,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            assertThat(dbUser.active).isTrue()
            assertThat(dbUser.localeKey).isEqualTo(LocaleKey.DANISH)
            assertThat(dbUser.type).isEqualTo(BRAND_USER)
        }

        serviceEventFixture.updateUser(userToken) { userEvent ->
            userEvent.copy(
                active = false,
            )
        }
        transactor.callPrimaryReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            assertThat(dbUser.active).isFalse()
            assertThat(dbUser.localeKey).isEqualTo(LocaleKey.DANISH)
            assertThat(dbUser.type).isEqualTo(BRAND_USER)
        }

        serviceEventFixture.updateUser(userToken) { userEvent ->
            userEvent.copy(
                type = ADMIN,
            )
        }
        transactor.callPrimaryReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            assertThat(dbUser.active).isFalse()
            assertThat(dbUser.localeKey).isEqualTo(LocaleKey.DANISH)
            assertThat(dbUser.type).isEqualTo(ADMIN)
        }

        serviceEventFixture.updateUser(userToken) { userEvent ->
            userEvent.copy(
                validFullName = "Riley Initial-Reviewer",
            )
        }
        transactor.callPrimaryReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            assertThat(dbUser.fullName).isEqualTo("Riley Initial-Reviewer")
        }
    }

    @Test
    fun `track non brand users`() {
        val userEvent = serviceEventFixture.createAdminUser()
        transactor.callPrimaryReadOnly { session ->
            assertThat(UserQueries.existsWithToken(session, userEvent.token)).isTrue()
        }
    }
}
