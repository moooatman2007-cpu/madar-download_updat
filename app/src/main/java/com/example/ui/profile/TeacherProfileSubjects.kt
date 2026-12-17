package com.example.ui.profile

import com.example.core.model.StageSubjectCatalog
import com.example.core.model.parseTeacherSubjects

data class TeacherProfileSubjectSelection(
    val selectedSubjectIds: Set<String>,
    val customSubject: String
)

/**
 * Restores a profile's structured subjects, falling back to the legacy display
 * string for accounts created before public.teachers.subjects existed.
 */
object TeacherProfileSubjects {
    fun restore(
        educationalStage: String?,
        structuredSubjects: List<String>,
        legacySubject: String?
    ): TeacherProfileSubjectSelection {
        val rawSaved = structuredSubjects
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .ifEmpty { parseTeacherSubjects(legacySubject) }
        val saved = rawSaved.map { subject ->
            StageSubjectCatalog.canonicalSubjectId(educationalStage, subject) ?: subject
        }.distinct()

        val catalogIds = StageSubjectCatalog.getCatalogSubjectIds(educationalStage).toSet()
        if (saved.isEmpty()) {
            return TeacherProfileSubjectSelection(emptySet(), "")
        }

        if (!StageSubjectCatalog.isMultiSubjectStage(educationalStage)) {
            val first = saved.first()
            return if (first in catalogIds) {
                TeacherProfileSubjectSelection(setOf(first), "")
            } else {
                TeacherProfileSubjectSelection(
                    setOf(StageSubjectCatalog.CUSTOM_SUBJECT_ID),
                    if (first == StageSubjectCatalog.CUSTOM_SUBJECT_ID) "" else first
                )
            }
        }

        val selected = saved.filter { it in catalogIds }.toMutableSet()
        val customValues = saved.filter {
            it !in catalogIds && it != StageSubjectCatalog.CUSTOM_SUBJECT_ID
        }
        if (customValues.isNotEmpty() || StageSubjectCatalog.CUSTOM_SUBJECT_ID in saved) {
            selected += StageSubjectCatalog.CUSTOM_SUBJECT_ID
        }

        return TeacherProfileSubjectSelection(
            selectedSubjectIds = selected,
            customSubject = customValues.joinToString("، ")
        )
    }

    fun resolve(
        educationalStage: String?,
        selectedSubjectIds: Set<String>,
        customSubject: String
    ): List<String> = StageSubjectCatalog.resolveFinalSubjects(
        stage = educationalStage,
        selectedSubjectIds = selectedSubjectIds,
        customSubject = customSubject
    )
}
