package com.example

import com.example.core.model.EducationalStages
import com.example.core.model.StageSubjectCatalog
import com.example.core.model.parseTeacherSubjects
import com.example.ui.profile.TeacherProfileSubjects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeacherProfileSubjectsTest {

    @Test
    fun `legacy subject summary parses Arabic and ASCII commas without duplicates`() {
        assertEquals(
            listOf("اللغة العربية", "الرياضيات", "العلوم"),
            parseTeacherSubjects("اللغة العربية، الرياضيات, العلوم، الرياضيات")
        )
    }

    @Test
    fun `profile restore prefers the structured array over the legacy summary`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.PRIMARY,
            structuredSubjects = listOf("الرياضيات", "اللغة العربية"),
            legacySubject = "علوم"
        )

        assertEquals(
            setOf("الرياضيات", "اللغة العربية"),
            restored.selectedSubjectIds
        )
        assertEquals("", restored.customSubject)
    }

    @Test
    fun `primary profile restores multiple catalog subjects and one custom subject`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.PRIMARY,
            structuredSubjects = listOf("اللغة العربية", "العلوم", "الخط العربي"),
            legacySubject = "ignored"
        )

        assertEquals(
            setOf("اللغة العربية", "العلوم", StageSubjectCatalog.CUSTOM_SUBJECT_ID),
            restored.selectedSubjectIds
        )
        assertEquals("الخط العربي", restored.customSubject)
        assertEquals(
            listOf("اللغة العربية", "العلوم", "الخط العربي"),
            TeacherProfileSubjects.resolve(
                EducationalStages.PRIMARY,
                restored.selectedSubjectIds,
                restored.customSubject
            )
        )
    }

    @Test
    fun `legacy primary summary restores all known subjects`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.PRIMARY,
            structuredSubjects = emptyList(),
            legacySubject = "اللغة العربية، الرياضيات، العلوم"
        )

        assertEquals(
            setOf("اللغة العربية", "الرياضيات", "العلوم"),
            restored.selectedSubjectIds
        )
        assertTrue(restored.customSubject.isEmpty())
    }

    @Test
    fun `legacy abbreviated subject names map to the current stage catalog`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.PRIMARY,
            structuredSubjects = emptyList(),
            legacySubject = "لغة عربية، رياضيات، علوم"
        )

        assertEquals(
            setOf("اللغة العربية", "الرياضيات", "العلوم"),
            restored.selectedSubjectIds
        )
        assertTrue(restored.customSubject.isEmpty())
    }

    @Test
    fun `legacy secondary English label maps to first foreign language`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.SECONDARY,
            structuredSubjects = emptyList(),
            legacySubject = "لغة إنجليزية"
        )

        assertEquals(setOf("اللغة الأجنبية الأولى"), restored.selectedSubjectIds)
    }

    @Test
    fun `single subject stages never restore multiple selected chips`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.SECONDARY,
            structuredSubjects = listOf("الفيزياء", "الكيمياء"),
            legacySubject = null
        )

        assertEquals(setOf("الفيزياء"), restored.selectedSubjectIds)
        assertTrue(restored.customSubject.isEmpty())
    }

    @Test
    fun `baccalaureate advanced subject restores in the baccalaureate curriculum`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.BACCALAUREATE,
            structuredSubjects = listOf("الأحياء (مستوى متقدم)"),
            legacySubject = null
        )

        assertEquals(setOf("الأحياء (مستوى متقدم)"), restored.selectedSubjectIds)
        assertEquals(
            listOf("الأحياء (مستوى متقدم)"),
            TeacherProfileSubjects.resolve(
                EducationalStages.BACCALAUREATE,
                restored.selectedSubjectIds,
                restored.customSubject
            )
        )
    }

    @Test
    fun `missing legacy subject stays empty instead of guessing a subject`() {
        val restored = TeacherProfileSubjects.restore(
            educationalStage = EducationalStages.PREPARATORY,
            structuredSubjects = emptyList(),
            legacySubject = null
        )

        assertTrue(restored.selectedSubjectIds.isEmpty())
        assertTrue(restored.customSubject.isEmpty())
    }
}
