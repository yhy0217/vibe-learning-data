package com.faire.core.jobqueue

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.CurrentUserEntity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.JOBS)
internal class EntitySpecificMqJobTest {
    private val retailerToken = Token.generate<TokenType.RETAILER>()
    private val brandToken = Token.generate<TokenType.BRAND>()
    private val userToken = Token.generate<TokenType.USER>()

    private class TestJob(private val entity: CurrentUserEntity) : EntitySpecificMqJob {
        override fun currentUserEntity(): CurrentUserEntity {
            return entity
        }
    }

    @Test
    fun `loggingMdcContext for Retailer`() {
        val job = TestJob(CurrentUserEntity.Retailer(retailerToken))
        assertThat(job.loggingMdcContext).isEqualTo(
            mapOf(LogMetadataKeys.JOB_RETAILER_TOKEN to retailerToken.toString()),
        )
    }

    @Test
    fun `loggingMdcContext for Brand`() {
        val job = TestJob(CurrentUserEntity.Brand(brandToken))
        assertThat(job.loggingMdcContext).isEqualTo(
            mapOf(LogMetadataKeys.JOB_BRAND_TOKEN to brandToken.toString()),
        )
    }

    @Test
    fun `loggingMdcContext for EditAsBrand`() {
        val job = TestJob(CurrentUserEntity.EditAsBrand(userToken, brandToken))
        assertThat(job.loggingMdcContext).isEqualTo(
            mapOf(
                LogMetadataKeys.JOB_BRAND_TOKEN to brandToken.toString(),
                LogMetadataKeys.JOB_USER_TOKEN to userToken.toString(),
            ),
        )
    }

    @Test
    fun `loggingMdcContext for User`() {
        val job = TestJob(CurrentUserEntity.User(userToken))
        assertThat(job.loggingMdcContext).isEqualTo(
            mapOf(LogMetadataKeys.JOB_USER_TOKEN to userToken.toString()),
        )
    }

    @Test
    fun `loggingMdcContext for NoEntity`() {
        val job = TestJob(CurrentUserEntity.NoEntity)
        assertThat(job.loggingMdcContext).isEmpty()
    }
}
