package com.faire.layout.migrating

import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.jobqueue.MqJob
import com.faire.localization.LocaleKey

@JobRequiresOptInForTest(category = JobRequiresOptInForTest.Category.LAYOUT)
data class GlobalLayoutCalculatorJob(
    @Deprecated("Not in use anymore")
    val localeKey: LocaleKey? = null,
    @Deprecated("Not in use anymore")
    val runLowPriorityRecommenders: Boolean? = null,
) : MqJob
