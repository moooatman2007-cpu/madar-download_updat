package com.example

import com.example.core.model.Exam
import com.example.ui.groups.GroupExamAnalytics
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupExamAnalyticsTest {
    @Test
    fun ranksStudentsAndCalculatesGroupAverageAndPassCount() {
        val summary = GroupExamAnalytics.summarize(
            listOf(
                Exam("e1", "s1", date = "2026-12-01", examName = "أسبوعي", score = 9.0, maxScore = 10.0),
                Exam("e2", "s2", date = "2026-12-01", examName = "أسبوعي", score = 4.0, maxScore = 10.0),
                Exam("e3", "s3", date = "2026-12-01", examName = "أسبوعي", score = 9.0, maxScore = 10.0)
            )
        ).single()
        assertEquals(73.333, summary.averagePercentage, 0.01)
        assertEquals(2, summary.passedCount)
        assertEquals(listOf(1, 1, 3), summary.rankedResults.map { it.rank })
    }

    @Test
    fun comparesLatestExamWithPreviousExamOfSameNameAndSubject() {
        val summaries = GroupExamAnalytics.summarize(
            listOf(
                Exam("new1", "s1", date = "2026-12-10", examName = "أسبوعي", subject = "نحو", score = 8.0, maxScore = 10.0),
                Exam("new2", "s2", date = "2026-12-10", examName = "أسبوعي", subject = "نحو", score = 6.0, maxScore = 10.0),
                Exam("old1", "s1", date = "2026-12-03", examName = "أسبوعي", subject = "نحو", score = 5.0, maxScore = 10.0),
                Exam("old2", "s2", date = "2026-12-03", examName = "أسبوعي", subject = "نحو", score = 5.0, maxScore = 10.0)
            )
        )
        assertEquals(70.0, summaries[0].averagePercentage, 0.001)
        assertEquals(20.0, summaries[0].changeFromPrevious!!, 0.001)
    }

    @Test
    fun ignoresEntriesWithInvalidMaximumScore() {
        val summaries = GroupExamAnalytics.summarize(
            listOf(Exam("bad", "s1", date = "2026-12-01", examName = "اختبار", score = 5.0, maxScore = 0.0))
        )
        assertEquals(0, summaries.size)
    }
}
