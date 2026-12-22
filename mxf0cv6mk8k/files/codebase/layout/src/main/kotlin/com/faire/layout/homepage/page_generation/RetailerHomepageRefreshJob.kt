package com.faire.layout.homepage.page_generation

import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.jobqueue.MqJob

@JobRequiresOptInForTest(category = JobRequiresOptInForTest.Category.LAYOUT)
class RetailerHomepageRefreshJob : MqJob
