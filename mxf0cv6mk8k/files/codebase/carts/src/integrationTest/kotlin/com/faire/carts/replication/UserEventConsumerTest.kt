package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.UserQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.initial
import com.faire.core.cache.WireAdapter
import com.faire.core.email.EmailAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.LetterImages
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UserEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `upserting user`() {
        val retailerToken = Token.generate<RETAILER>()
        val userToken = Token.generate<USER>()
        testSetupHelper.createUser(
            token = userToken,
            ownedRetailerToken = retailerToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            assertThat(dbUser.localeKey).isEqualTo(LocaleKey.ENGLISH)
        }

        val newRetailerToken = Token.generate<RETAILER>()
        testSetupHelper.updateUser(userToken) { event ->
            event.copy(
                localeKey = LocaleKey.DANISH,
                retailerToken = newRetailerToken,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            assertThat(dbUser.localeKey).isEqualTo(LocaleKey.DANISH)
        }
    }

    @Test
    fun `replicating a user publishes a batch upsert flattened retailer job`() {
        val retailerUserTester = retailerUserTesterFactory.create(
            emailAddress = "before@example.com",
            localeKey = LocaleKey.ENGLISH,
        )

        jobPublisher.clearJobs<BatchUpsertDbRetailerFlattenedJob>()

        testSetupHelper.updateUser(retailerUserTester.userToken) { event ->
            event.copy(
                emailAddress = EmailAddress.parse("after@example.com")!!,
                localeKey = LocaleKey.DANISH,
            )
        }

        assertThat(jobPublisher.publishedJobs<BatchUpsertDbRetailerFlattenedJob>().single().retailerTokens)
            .containsExactly(retailerUserTester.retailerToken)
    }

    @Test
    fun `user names and profile image should be synced`() {
        val userToken = Token.generate<USER>()
        val profileImageToken: Token<IMAGE> = Token.generate()
        testSetupHelper.createUser(
            token = userToken,
            imageToken = profileImageToken,
            firstName = "Justin",
            lastName = "Bieber",
            validFullName = "Justin Bieber",
        )

        transactor.callReplicaReadOnly { session ->
            val dbUser = UserQueries.findByToken(session, userToken)
            with(dbUser) {
                assertThat(firstName).isEqualTo("Justin")
                assertThat(lastName).isEqualTo("Bieber")
                assertThat(fullName).isEqualTo("Justin Bieber")
                assertThat(profileImage!!.token).isEqualTo(profileImageToken)
                assertThat(getProfileImageOrDefault(wireAdapter).token).isEqualTo(profileImageToken.id)
                assertThat(defaultProfileImage).isEqualTo(
                    LetterImages.getImageForLetter(firstName.initial()).copy(tags = listOf("default")),
                )
            }
        }
    }
}
