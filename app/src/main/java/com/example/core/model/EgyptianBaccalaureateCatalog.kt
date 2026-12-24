package com.example.core.model

/**
 * Curated Egyptian Baccalaureate grade presets based on Ministerial Decision 156/2026.
 *
 * Each preset is stored as an ordinary teacher-owned grade name. This intentionally
 * reuses the existing grade_id relationships so students, groups, attendance,
 * payments, exams and reports keep working without a data migration.
 */
data class EgyptianBaccalaureateGradePreset(
    val gradeName: String,
    val pickerLabel: String,
    val yearLabel: String,
    val trackName: String,
    val subjectsSummary: String
)

object EgyptianBaccalaureateCatalog {
    private const val FIRST_YEAR = "الأول الثانوي"
    private const val SECOND_YEAR = "الثاني الثانوي"
    private const val THIRD_YEAR = "الثالث الثانوي"

    private const val SECOND_YEAR_COMMON =
        "المواد المشتركة المضافة للمجموع: اللغة العربية، اللغة الأجنبية الأولى، التاريخ المصري."

    private const val SECOND_YEAR_NOT_SCORED =
        "الثقافة المالية لا تضاف للمجموع، والتربية الرياضية نشاط عملي لا تضاف درجاته للمجموع."

    private const val THIRD_YEAR_NOT_SCORED =
        "التربية الدينية مادة نجاح ورسوب ويشترط للنجاح 70%، ونشاط التربية الرياضية لا يضاف للمجموع."

    private const val FIRST_YEAR_COMMON =
        "المواد المضافة للمجموع: اللغة العربية، التاريخ المصري، الرياضيات، العلوم المتكاملة، الفلسفة والمنطق، واللغة الأجنبية الأولى. ومواد النجاح والرسوب أو غير المضافة للمجموع تشمل التربية الدينية واللغة الأجنبية الثانية والبرمجة والذكاء الاصطناعي والتربية الرياضية."

    val gradePresets: List<EgyptianBaccalaureateGradePreset> = listOf(
        EgyptianBaccalaureateGradePreset(
            gradeName = "$FIRST_YEAR — البكالوريا المصرية — السنة التمهيدية المشتركة",
            pickerLabel = "الأول الثانوي — السنة التمهيدية المشتركة",
            yearLabel = FIRST_YEAR,
            trackName = "مرحلة مشتركة قبل اختيار المسار",
            subjectsSummary = "$FIRST_YEAR_COMMON لا يوجد مسار تخصصي في السنة الأولى."
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$SECOND_YEAR — البكالوريا المصرية — مسار الطب وعلوم الحياة",
            pickerLabel = "الثاني الثانوي — الطب وعلوم الحياة",
            yearLabel = SECOND_YEAR,
            trackName = "مسار الطب وعلوم الحياة",
            subjectsSummary = "$SECOND_YEAR_COMMON المادة التخصصية: اختيار مادة واحدة من الرياضيات أو الفيزياء. $SECOND_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$SECOND_YEAR — البكالوريا المصرية — مسار الهندسة وعلوم الحاسب",
            pickerLabel = "الثاني الثانوي — الهندسة وعلوم الحاسب",
            yearLabel = SECOND_YEAR,
            trackName = "مسار الهندسة وعلوم الحاسب",
            subjectsSummary = "$SECOND_YEAR_COMMON المادة التخصصية: اختيار مادة واحدة من الكيمياء أو البرمجة والذكاء الاصطناعي. $SECOND_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$SECOND_YEAR — البكالوريا المصرية — مسار الأعمال",
            pickerLabel = "الثاني الثانوي — الأعمال",
            yearLabel = SECOND_YEAR,
            trackName = "مسار الأعمال",
            subjectsSummary = "$SECOND_YEAR_COMMON المادة التخصصية: اختيار مادة واحدة من المحاسبة أو إدارة الأعمال. $SECOND_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$SECOND_YEAR — البكالوريا المصرية — مسار الآداب والفنون",
            pickerLabel = "الثاني الثانوي — الآداب والفنون",
            yearLabel = SECOND_YEAR,
            trackName = "مسار الآداب والفنون",
            subjectsSummary = "$SECOND_YEAR_COMMON المادة التخصصية: اختيار مادة واحدة من علم النفس أو اللغة الأجنبية الثانية. $SECOND_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$THIRD_YEAR — البكالوريا المصرية — مسار الطب وعلوم الحياة",
            pickerLabel = "الثالث الثانوي — الطب وعلوم الحياة",
            yearLabel = THIRD_YEAR,
            trackName = "مسار الطب وعلوم الحياة",
            subjectsSummary = "المادتان التخصصيتان المضافتان للمجموع: الأحياء (مستوى متقدم)، والكيمياء (مستوى متقدم). $THIRD_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$THIRD_YEAR — البكالوريا المصرية — مسار الهندسة وعلوم الحاسب",
            pickerLabel = "الثالث الثانوي — الهندسة وعلوم الحاسب",
            yearLabel = THIRD_YEAR,
            trackName = "مسار الهندسة وعلوم الحاسب",
            subjectsSummary = "المادتان التخصصيتان المضافتان للمجموع: الرياضيات (مستوى متقدم)، والفيزياء (مستوى متقدم). $THIRD_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$THIRD_YEAR — البكالوريا المصرية — مسار الأعمال",
            pickerLabel = "الثالث الثانوي — الأعمال",
            yearLabel = THIRD_YEAR,
            trackName = "مسار الأعمال",
            subjectsSummary = "المادتان التخصصيتان المضافتان للمجموع: الاقتصاد (مستوى متقدم)، والرياضيات. $THIRD_YEAR_NOT_SCORED"
        ),
        EgyptianBaccalaureateGradePreset(
            gradeName = "$THIRD_YEAR — البكالوريا المصرية — مسار الآداب والفنون",
            pickerLabel = "الثالث الثانوي — الآداب والفنون",
            yearLabel = THIRD_YEAR,
            trackName = "مسار الآداب والفنون",
            subjectsSummary = "المادتان التخصصيتان المضافتان للمجموع: الجغرافيا (مستوى متقدم)، والإحصاء. $THIRD_YEAR_NOT_SCORED"
        )
    )

    fun findPreset(gradeName: String?): EgyptianBaccalaureateGradePreset? =
        gradePresets.firstOrNull { it.gradeName == gradeName?.trim() }
}
