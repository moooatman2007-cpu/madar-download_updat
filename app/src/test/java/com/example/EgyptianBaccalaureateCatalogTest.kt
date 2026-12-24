package com.example

import com.example.core.model.EducationalStages
import com.example.core.model.EgyptianBaccalaureateCatalog
import com.example.core.model.StageSubjectCatalog
import com.example.core.model.SubjectCurriculum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EgyptianBaccalaureateCatalogTest {
    @Test
    fun `catalog exposes each of the four tracks in years two and three`() {
        assertEquals(9, EgyptianBaccalaureateCatalog.gradePresets.size)
        val specializationYears = EgyptianBaccalaureateCatalog.gradePresets
            .filter { it.yearLabel == "الثاني الثانوي" || it.yearLabel == "الثالث الثانوي" }
        assertEquals(
            setOf(
                "مسار الطب وعلوم الحياة",
                "مسار الهندسة وعلوم الحاسب",
                "مسار الأعمال",
                "مسار الآداب والفنون"
            ),
            specializationYears.map { it.trackName }.toSet()
        )
        assertEquals(1, EgyptianBaccalaureateCatalog.gradePresets.count { it.yearLabel == "الأول الثانوي" })
        assertEquals(4, EgyptianBaccalaureateCatalog.gradePresets.count { it.yearLabel == "الثاني الثانوي" })
        assertEquals(4, EgyptianBaccalaureateCatalog.gradePresets.count { it.yearLabel == "الثالث الثانوي" })
    }

    @Test
    fun `first year is a shared preparatory year without an early track assignment`() {
        val firstYear = EgyptianBaccalaureateCatalog.gradePresets.single {
            it.yearLabel == "الأول الثانوي"
        }
        assertTrue(firstYear.gradeName.contains("السنة التمهيدية المشتركة"))
        assertTrue(firstYear.subjectsSummary.contains("لا توجد مواد تخصصية"))
        assertTrue(firstYear.trackName.contains("قبل اختيار المسار"))
    }

    @Test
    fun `general secondary and Baccalaureate subjects are separated in the catalog`() {
        val allSecondary = StageSubjectCatalog.getSubjectsForStage(
            EducationalStages.SECONDARY,
            includeOtherOption = false
        )
        val general = allSecondary.filter { it.curriculum == SubjectCurriculum.GENERAL }.map { it.id }.toSet()
        val baccalaureate = allSecondary.filter {
            it.curriculum == SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        }.map { it.id }.toSet()

        assertTrue(general.contains("اللغة العربية"))
        assertTrue(general.contains("الفيزياء"))
        assertFalse(general.contains("التاريخ المصري"))
        assertTrue(baccalaureate.contains("التاريخ المصري"))
        assertTrue(baccalaureate.contains("البرمجة والذكاء الاصطناعي"))
        assertTrue(general.intersect(baccalaureate).isEmpty())
    }

    @Test
    fun `all baccalaureate grade presets remain visible to secondary teachers`() {
        EgyptianBaccalaureateCatalog.gradePresets.forEach { preset ->
            assertTrue(
                preset.gradeName,
                EducationalStages.isGradeMatchingStage(preset.gradeName, EducationalStages.SECONDARY)
            )
        }
    }

    @Test
    fun `second year tracks have one elective and financial culture does not count`() {
        val secondYear = EgyptianBaccalaureateCatalog.gradePresets.filter { it.yearLabel == "الثاني الثانوي" }
        secondYear.forEach { preset ->
            assertTrue(preset.subjectsSummary, preset.subjectsSummary.contains("اختيار مادة واحدة"))
            assertTrue(preset.subjectsSummary, preset.subjectsSummary.contains("الثقافة المالية لا تضاف للمجموع"))
            assertTrue(preset.subjectsSummary, preset.subjectsSummary.contains("التربية الرياضية"))
            assertFalse(preset.subjectsSummary, preset.subjectsSummary.contains("التربية الدينية مادة نجاح ورسوب"))
        }
    }

    @Test
    fun `third year tracks require two specialization subjects and religion pass mark`() {
        val thirdYear = EgyptianBaccalaureateCatalog.gradePresets.filter { it.yearLabel == "الثالث الثانوي" }
        thirdYear.forEach { preset ->
            assertTrue(preset.subjectsSummary, preset.subjectsSummary.contains("المادتان التخصصيتان"))
            assertTrue(preset.subjectsSummary, preset.subjectsSummary.contains("70%"))
            assertTrue(preset.subjectsSummary, preset.subjectsSummary.contains("التربية الرياضية"))
        }
    }

    @Test
    fun `preset lookup does not guess or alter ordinary secondary grades`() {
        assertEquals(null, EgyptianBaccalaureateCatalog.findPreset("الثاني الثانوي"))
        assertEquals(
            EgyptianBaccalaureateCatalog.gradePresets.first(),
            EgyptianBaccalaureateCatalog.findPreset(EgyptianBaccalaureateCatalog.gradePresets.first().gradeName)
        )
    }
}
