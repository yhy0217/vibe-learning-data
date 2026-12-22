package com.faire.core.jobqueue

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.jobqueue.amazonsqs.SqsLeaseDomain
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.JOBS)
internal class SqsLeaseDomainTest {
    @Test
    fun `scopes non-prod lease domains by environment name`() {
        assertThat(SqsLeaseDomain.forQueue("process-taktile-webhook", FakeEnv(Env.STAGING2)))
            .isEqualTo("sqs:staging2:process-taktile-webhook")
        assertThat(SqsLeaseDomain.forQueue("process-taktile-webhook", FakeEnv(Env.PRERELEASE)))
            .isEqualTo("sqs:prerelease:process-taktile-webhook")
        assertThat(SqsLeaseDomain.forQueue("process-taktile-webhook", FakeEnv(Env.TEST)))
            .isEqualTo("sqs:test:process-taktile-webhook")
    }

    @Test
    fun `keeps production lease domains without environment name`() {
        assertThat(SqsLeaseDomain.forQueue("process-taktile-webhook", FakeEnv(Env.PRODUCTION)))
            .isEqualTo("sqs:process-taktile-webhook")
        assertThat(SqsLeaseDomain.forQueue("process-taktile-webhook", FakeEnv(Env.TOOLS)))
            .isEqualTo("sqs:process-taktile-webhook")
    }
}
