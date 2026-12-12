package com.example.ui.groups

import com.example.core.model.Exam

data class RankedGroupExamResult(val studentId: String, val score: Double, val maxScore: Double, val percentage: Double, val rank: Int)
data class GroupExamSummary(
    val key: String, val date: String, val name: String, val subject: String?, val maxScore: Double,
    val averagePercentage: Double, val passedCount: Int, val studentCount: Int,
    val rankedResults: List<RankedGroupExamResult>, val changeFromPrevious: Double?
)

object GroupExamAnalytics {
    const val DEFAULT_PASS_PERCENTAGE = 50.0

    fun summarize(exams: List<Exam>): List<GroupExamSummary> {
        val grouped = exams.filter { it.maxScore > 0.0 && it.score >= 0.0 }
            .groupBy { listOf(it.date, it.examName.trim(), it.subject.orEmpty().trim(), it.maxScore.toString()).joinToString("|") }
            .map { (key, rows) ->
                val first = rows.first()
                val ranked = rows.map { exam -> exam to (exam.score / exam.maxScore * 100.0) }
                    .sortedWith(compareByDescending<Pair<Exam, Double>> { it.second }.thenBy { it.first.studentId })
                var lastRank = 0
                var previousPercentage: Double? = null
                val rankedResults = ranked.mapIndexed { index, (exam, percentage) ->
                    val rank = if (previousPercentage != null && kotlin.math.abs(percentage - previousPercentage!!) < 0.0001) {
                        lastRank
                    } else {
                        index + 1
                    }
                    lastRank = rank
                    previousPercentage = percentage
                    RankedGroupExamResult(exam.studentId, exam.score, exam.maxScore, percentage, rank)
                }
                GroupExamSummary(
                    key, first.date, first.examName, first.subject, first.maxScore,
                    rankedResults.map { it.percentage }.average(),
                    rankedResults.count { it.percentage >= DEFAULT_PASS_PERCENTAGE },
                    rankedResults.size, rankedResults, null
                )
            }
            .sortedWith(compareByDescending<GroupExamSummary> { it.date }.thenByDescending { it.name })

        return grouped.mapIndexed { index, current ->
            val previous = grouped.drop(index + 1).firstOrNull {
                it.name == current.name && it.subject == current.subject && it.maxScore == current.maxScore
            }
            current.copy(changeFromPrevious = previous?.let { current.averagePercentage - it.averagePercentage })
        }
    }
}
