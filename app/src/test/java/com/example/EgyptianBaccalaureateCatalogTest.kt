package com.example

import com.example.core.model.EducationalStages
import com.example.core.model.EgyptianBaccalaureateCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EgyptianBaccalaureateCatalogTest {
    @Test
    fun `catalog exposes each of the four tracks in years two and three`() {
        assertEquals(8, EgyptianBaccalaureateCatalog.gradePresets.size)
        assertEquals(
            setOf(
                "مسار الطب وعلوم الحياة",
                "مسار الهندسة وعلوم الحاسب",
                "مسار الأعمال",
                "مسار الآداب والفنون"
            ),
            EgyptianBaccalaureateCatalog.gradePresets.map { it.trackName }.toSet()
        )
        assertEquals(4, EgyptianBaccalaureateCatalog.gradePresets.count { it.yearLabel == "الثاني الثانوي" })
        assertEquals(4, EgyptianBaccalaureateCatalog.gradePresets.count { it.yearLabel == "الثالث الثانوي" })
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
