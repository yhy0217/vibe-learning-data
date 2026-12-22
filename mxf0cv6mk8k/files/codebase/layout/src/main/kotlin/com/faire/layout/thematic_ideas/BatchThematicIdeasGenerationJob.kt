package com.faire.layout.thematic_ideas

import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.jobqueue.MqJob

@JobRequiresOptInForTest(category = JobRequiresOptInForTest.Category.LAYOUT)
class BatchThematicIdeasGenerationJob : MqJob
