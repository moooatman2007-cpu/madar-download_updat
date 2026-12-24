package com.example.core.model

enum class SubjectIconType {
    ARABIC,
    MATH,
    ENGLISH,
    SCIENCE,
    SOCIAL_STUDIES,
    RELIGION,
    ICT,
    SKILLS,
    FOREIGN_LANG_1,
    FOREIGN_LANG_2,
    PHYSICS,
    CHEMISTRY,
    BIOLOGY,
    GEOLOGY,
    HISTORY,
    GEOGRAPHY,
    PHILOSOPHY,
    PSYCHOLOGY,
    OTHER
}

data class EducationalStageOption(
    val id: String,
    val title: String,
    val description: String,
    val gradeRangeLabel: String
)

enum class SubjectCurriculum {
    GENERAL,
    EGYPTIAN_BACCALAUREATE
}

data class SubjectOption(
    val id: String,
    val name: String,
    val subtitle: String? = null,
    val iconType: SubjectIconType = SubjectIconType.ARABIC,
    val isCustomOption: Boolean = false,
    val curriculum: SubjectCurriculum = SubjectCurriculum.GENERAL
)

/**
 * Centralized, extensible Stage -> Available Subjects source of truth for MADAR.
 * Prevents flat subject mixing across stages while keeping existing specialties compatible.
 */
object StageSubjectCatalog {

    const val CUSTOM_SUBJECT_ID = "أخرى"
    const val CUSTOM_SUBJECT_LABEL = "مادة أخرى"
    const val ALL_PRIMARY_SUBJECTS_LABEL = "جميع مواد المرحلة الابتدائية"

    val STAGE_OPTIONS: List<EducationalStageOption> = listOf(
        EducationalStageOption(
            id = EducationalStages.PRIMARY,
            title = "المرحلة الابتدائية",
            description = "الصفوف الأول حتى السادس الابتدائي",
            gradeRangeLabel = "6 صفوف دراسية"
        ),
        EducationalStageOption(
            id = EducationalStages.PREPARATORY,
            title = "المرحلة الإعدادية",
            description = "الصفوف الأول حتى الثالث الإعدادي",
            gradeRangeLabel = "3 صفوف دراسية"
        ),
        EducationalStageOption(
            id = EducationalStages.SECONDARY,
            title = "الثانوية العامة",
            description = "الصفوف الأول حتى الثالث الثانوي بالنظام العام",
            gradeRangeLabel = "3 صفوف دراسية"
        ),
        EducationalStageOption(
            id = EducationalStages.BACCALAUREATE,
            title = "البكالوريا المصرية",
            description = "سنة تمهيدية مشتركة، ثم أربعة مسارات تخصصية في الصفين الثاني والثالث",
            gradeRangeLabel = "3 سنوات دراسية"
        )
    )

    private val PRIMARY_SUBJECTS: List<SubjectOption> = listOf(
        SubjectOption(
            id = "اللغة العربية",
            name = "اللغة العربية",
            iconType = SubjectIconType.ARABIC
        ),
        SubjectOption(
            id = "الرياضيات",
            name = "الرياضيات",
            iconType = SubjectIconType.MATH
        ),
        SubjectOption(
            id = "اللغة الإنجليزية",
            name = "اللغة الإنجليزية",
            iconType = SubjectIconType.ENGLISH
        ),
        SubjectOption(
            id = "العلوم",
            name = "العلوم",
            iconType = SubjectIconType.SCIENCE
        ),
        SubjectOption(
            id = "الدراسات الاجتماعية",
            name = "الدراسات الاجتماعية",
            iconType = SubjectIconType.SOCIAL_STUDIES
        ),
        SubjectOption(
            id = "التربية الدينية والقرآن الكريم",
            name = "التربية الدينية والقرآن الكريم",
            iconType = SubjectIconType.RELIGION
        ),
        SubjectOption(
            id = "تكنولوجيا المعلومات والاتصالات",
            name = "تكنولوجيا المعلومات والاتصالات",
            iconType = SubjectIconType.ICT
        ),
        SubjectOption(
            id = "المهارات المهنية",
            name = "المهارات المهنية",
            iconType = SubjectIconType.SKILLS
        )
    )

    private val PREPARATORY_SUBJECTS: List<SubjectOption> = listOf(
        SubjectOption(
            id = "اللغة العربية",
            name = "اللغة العربية",
            iconType = SubjectIconType.ARABIC
        ),
        SubjectOption(
            id = "الرياضيات",
            name = "الرياضيات",
            iconType = SubjectIconType.MATH
        ),
        SubjectOption(
            id = "اللغة الإنجليزية",
            name = "اللغة الإنجليزية",
            iconType = SubjectIconType.ENGLISH
        ),
        SubjectOption(
            id = "العلوم",
            name = "العلوم",
            iconType = SubjectIconType.SCIENCE
        ),
        SubjectOption(
            id = "الدراسات الاجتماعية",
            name = "الدراسات الاجتماعية",
            iconType = SubjectIconType.SOCIAL_STUDIES
        ),
        SubjectOption(
            id = "التربية الدينية والقرآن الكريم",
            name = "التربية الدينية والقرآن الكريم",
            iconType = SubjectIconType.RELIGION
        ),
        SubjectOption(
            id = "اللغة الأجنبية الثانية",
            name = "اللغة الأجنبية الثانية",
            subtitle = "عند تدريسها",
            iconType = SubjectIconType.FOREIGN_LANG_2
        ),
        SubjectOption(
            id = "تكنولوجيا المعلومات والاتصالات",
            name = "تكنولوجيا المعلومات والاتصالات",
            iconType = SubjectIconType.ICT
        ),
        SubjectOption(
            id = "المهارات المهنية",
            name = "المهارات المهنية",
            iconType = SubjectIconType.SKILLS
        )
    )

    private val SECONDARY_SUBJECTS: List<SubjectOption> = listOf(
        SubjectOption(
            id = "اللغة العربية",
            name = "اللغة العربية",
            iconType = SubjectIconType.ARABIC
        ),
        SubjectOption(
            id = "اللغة الأجنبية الأولى",
            name = "اللغة الأجنبية الأولى",
            iconType = SubjectIconType.FOREIGN_LANG_1
        ),
        SubjectOption(
            id = "اللغة الأجنبية الثانية",
            name = "اللغة الأجنبية الثانية",
            iconType = SubjectIconType.FOREIGN_LANG_2
        ),
        SubjectOption(
            id = "الرياضيات",
            name = "الرياضيات",
            iconType = SubjectIconType.MATH
        ),
        SubjectOption(
            id = "الفيزياء",
            name = "الفيزياء",
            iconType = SubjectIconType.PHYSICS
        ),
        SubjectOption(
            id = "الكيمياء",
            name = "الكيمياء",
            iconType = SubjectIconType.CHEMISTRY
        ),
        SubjectOption(
            id = "الأحياء",
            name = "الأحياء",
            iconType = SubjectIconType.BIOLOGY
        ),
        SubjectOption(
            id = "الجيولوجيا وعلوم البيئة",
            name = "الجيولوجيا وعلوم البيئة",
            iconType = SubjectIconType.GEOLOGY
        ),
        SubjectOption(
            id = "التاريخ",
            name = "التاريخ",
            iconType = SubjectIconType.HISTORY
        ),
        SubjectOption(
            id = "الجغرافيا",
            name = "الجغرافيا",
            iconType = SubjectIconType.GEOGRAPHY
        ),
        SubjectOption(
            id = "الفلسفة والمنطق",
            name = "الفلسفة والمنطق",
            iconType = SubjectIconType.PHILOSOPHY
        ),
        SubjectOption(
            id = "علم النفس والاجتماع",
            name = "علم النفس والاجتماع",
            iconType = SubjectIconType.PSYCHOLOGY
        )
    )

    private val BACCALAUREATE_SUBJECTS: List<SubjectOption> = listOf(
        SubjectOption(
            id = "اللغة العربية",
            name = "اللغة العربية",
            subtitle = "مادة مشتركة في السنوات الثلاث",
            iconType = SubjectIconType.ARABIC,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "التاريخ المصري",
            name = "التاريخ المصري",
            subtitle = "مادة مشتركة في السنة التمهيدية والصف الثاني",
            iconType = SubjectIconType.HISTORY,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الرياضيات",
            name = "الرياضيات",
            subtitle = "مادة أساسية في السنة التمهيدية واختيار تخصصي في بعض المسارات",
            iconType = SubjectIconType.MATH,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "العلوم المتكاملة",
            name = "العلوم المتكاملة",
            subtitle = "مادة أساسية في السنة التمهيدية",
            iconType = SubjectIconType.SCIENCE,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الفلسفة والمنطق",
            name = "الفلسفة والمنطق",
            subtitle = "مادة أساسية في السنة التمهيدية",
            iconType = SubjectIconType.PHILOSOPHY,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "اللغة الأجنبية الأولى",
            name = "اللغة الأجنبية الأولى",
            subtitle = "مادة مشتركة في السنوات الثلاث",
            iconType = SubjectIconType.FOREIGN_LANG_1,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "التربية الدينية",
            name = "التربية الدينية",
            subtitle = "مادة نجاح ورسوب؛ يشترط النجاح بنسبة 70%",
            iconType = SubjectIconType.RELIGION,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "اللغة الأجنبية الثانية",
            name = "اللغة الأجنبية الثانية",
            subtitle = "مادة إضافية في السنة التمهيدية واختيار تخصصي في مسار الآداب والفنون",
            iconType = SubjectIconType.FOREIGN_LANG_2,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "البرمجة والذكاء الاصطناعي",
            name = "البرمجة والذكاء الاصطناعي",
            subtitle = "مادة إضافية في السنة التمهيدية واختيار تخصصي في مسار الهندسة وعلوم الحاسب",
            iconType = SubjectIconType.ICT,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "نشاط التربية الرياضية",
            name = "نشاط التربية الرياضية",
            subtitle = "نشاط عملي إجباري لا تضاف درجاته للمجموع",
            iconType = SubjectIconType.SKILLS,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "المحاسبة",
            name = "المحاسبة",
            subtitle = "الصف الثاني — مسار الأعمال",
            iconType = SubjectIconType.SKILLS,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "إدارة الأعمال",
            name = "إدارة الأعمال",
            subtitle = "الصف الثاني — مسار الأعمال",
            iconType = SubjectIconType.SKILLS,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "علم النفس",
            name = "علم النفس",
            subtitle = "الصف الثاني — مسار الآداب والفنون",
            iconType = SubjectIconType.PSYCHOLOGY,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الثقافة المالية",
            name = "الثقافة المالية",
            subtitle = "الصف الثاني — لا تضاف للمجموع",
            iconType = SubjectIconType.SKILLS,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الأحياء (مستوى متقدم)",
            name = "الأحياء (مستوى متقدم)",
            subtitle = "الصف الثالث — مسار الطب وعلوم الحياة",
            iconType = SubjectIconType.BIOLOGY,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الكيمياء (مستوى متقدم)",
            name = "الكيمياء (مستوى متقدم)",
            subtitle = "الصف الثالث — مسار الطب وعلوم الحياة",
            iconType = SubjectIconType.CHEMISTRY,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الرياضيات (مستوى متقدم)",
            name = "الرياضيات (مستوى متقدم)",
            subtitle = "الصف الثالث — مسار الهندسة وعلوم الحاسب",
            iconType = SubjectIconType.MATH,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الفيزياء (مستوى متقدم)",
            name = "الفيزياء (مستوى متقدم)",
            subtitle = "الصف الثالث — مسار الهندسة وعلوم الحاسب",
            iconType = SubjectIconType.PHYSICS,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الاقتصاد (مستوى متقدم)",
            name = "الاقتصاد (مستوى متقدم)",
            subtitle = "الصف الثالث — مسار الأعمال",
            iconType = SubjectIconType.MATH,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الجغرافيا (مستوى متقدم)",
            name = "الجغرافيا (مستوى متقدم)",
            subtitle = "الصف الثالث — مسار الآداب والفنون",
            iconType = SubjectIconType.GEOGRAPHY,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        ),
        SubjectOption(
            id = "الإحصاء",
            name = "الإحصاء",
            subtitle = "الصف الثالث — مسار الآداب والفنون",
            iconType = SubjectIconType.MATH,
            curriculum = SubjectCurriculum.EGYPTIAN_BACCALAUREATE
        )
    )

    private val OTHER_SUBJECT_OPTION = SubjectOption(
        id = CUSTOM_SUBJECT_ID,
        name = CUSTOM_SUBJECT_LABEL,
        subtitle = "أدخل اسم المادة يدوياً",
        iconType = SubjectIconType.OTHER,
        isCustomOption = true
    )

    /**
     * Previously hardcoded subject names in the legacy profile screen,
     * preserved for backward compatibility in recognition checks.
     */
    val LEGACY_SUBJECT_NAMES: List<String> = listOf(
        "قرآن كريم",
        "لغة عربية",
        "رياضيات",
        "لغة إنجليزية",
        "علوم",
        "دراسات اجتماعية",
        "أخرى"
    )

    fun canonicalStageId(stage: String?): String? {
        val norm = EducationalStages.normalizeArabic(stage)
        return when {
            norm.contains("بكالوريا") || norm.contains("باكالوريا") -> EducationalStages.BACCALAUREATE
            norm.contains("ابتدائي") -> EducationalStages.PRIMARY
            norm.contains("اعدادي") -> EducationalStages.PREPARATORY
            norm.contains("ثانوي") -> EducationalStages.SECONDARY
            else -> null
        }
    }

    fun isMultiSubjectStage(stage: String?): Boolean {
        return canonicalStageId(stage) == EducationalStages.PRIMARY
    }

    fun getStageOption(stage: String?): EducationalStageOption? {
        val id = canonicalStageId(stage) ?: return null
        return STAGE_OPTIONS.firstOrNull { it.id == id }
    }

    fun getSubjectsForStage(
        stage: String?,
        includeOtherOption: Boolean = true
    ): List<SubjectOption> {
        val base = when (canonicalStageId(stage)) {
            EducationalStages.PRIMARY -> PRIMARY_SUBJECTS
            EducationalStages.PREPARATORY -> PREPARATORY_SUBJECTS
            EducationalStages.SECONDARY -> SECONDARY_SUBJECTS
            EducationalStages.BACCALAUREATE -> BACCALAUREATE_SUBJECTS
            else -> emptyList()
        }
        if (base.isEmpty()) return emptyList()
        return if (includeOtherOption) base + OTHER_SUBJECT_OPTION else base
    }

    fun getCatalogSubjectIds(stage: String?): List<String> {
        return getSubjectsForStage(stage, includeOtherOption = false).map { it.id }
    }

    /**
     * Maps labels saved by older Madar versions to the current stage catalog.
     * Unknown or stage-incompatible values remain custom; they are never guessed.
     */
    fun canonicalSubjectId(stage: String?, subject: String?): String? {
        if (subject.isNullOrBlank()) return null
        val catalogIds = getCatalogSubjectIds(stage)
        val normalized = EducationalStages.normalizeArabic(subject)
        catalogIds.firstOrNull {
            EducationalStages.normalizeArabic(it) == normalized
        }?.let { return it }

        val alias = when (normalized) {
            EducationalStages.normalizeArabic("قرآن كريم") -> "التربية الدينية والقرآن الكريم"
            EducationalStages.normalizeArabic("لغة عربية") -> "اللغة العربية"
            EducationalStages.normalizeArabic("رياضيات") -> "الرياضيات"
            EducationalStages.normalizeArabic("علوم") -> "العلوم"
            EducationalStages.normalizeArabic("دراسات اجتماعية") -> "الدراسات الاجتماعية"
            EducationalStages.normalizeArabic("لغة إنجليزية") -> {
                if (canonicalStageId(stage) == EducationalStages.SECONDARY) {
                    "اللغة الأجنبية الأولى"
                } else {
                    "اللغة الإنجليزية"
                }
            }
            else -> return null
        }
        return alias.takeIf { it in catalogIds }
    }

    fun isSubjectAllowedForStage(stage: String?, subjectId: String?): Boolean {
        if (subjectId.isNullOrBlank()) return false
        return getSubjectsForStage(stage, includeOtherOption = true)
            .any { it.id == subjectId.trim() }
    }

    fun isAllCatalogSubjectsSelected(
        stage: String?,
        selectedSubjectIds: Set<String>
    ): Boolean {
        if (!isMultiSubjectStage(stage)) return false
        val catalogIds = getCatalogSubjectIds(stage)
        return catalogIds.isNotEmpty() && catalogIds.all { it in selectedSubjectIds }
    }

    fun resolveFinalSubject(selectedSubjectId: String, customSubject: String): String {
        val trimmedId = selectedSubjectId.trim()
        return if (trimmedId == CUSTOM_SUBJECT_ID) {
            customSubject.trim()
        } else {
            trimmedId
        }
    }

    fun resolveFinalSubjects(
        stage: String?,
        selectedSubjectIds: Set<String>,
        customSubject: String
    ): List<String> {
        if (selectedSubjectIds.isEmpty()) return emptyList()
        val catalogIds = getCatalogSubjectIds(stage)
        val normalizedSelected = selectedSubjectIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val ordered = mutableListOf<String>()

        catalogIds.forEach { catalogId ->
            if (catalogId in normalizedSelected) {
                ordered.add(catalogId)
            }
        }

        if (CUSTOM_SUBJECT_ID in normalizedSelected) {
            val trimmedCustom = customSubject.trim()
            if (trimmedCustom.isNotEmpty()) {
                ordered.add(trimmedCustom)
            }
        }

        return if (isMultiSubjectStage(stage)) {
            ordered.distinct()
        } else {
            ordered.take(1)
        }
    }

    fun formatSubjectsDisplay(resolvedSubjects: List<String>): String {
        return when (resolvedSubjects.size) {
            0 -> ""
            1 -> resolvedSubjects.first()
            else -> resolvedSubjects.joinToString("، ")
        }
    }

    fun isSubjectSelectionValid(
        stage: String?,
        selectedSubjectId: String,
        customSubject: String
    ): Boolean {
        if (!isSubjectAllowedForStage(stage, selectedSubjectId)) return false
        return resolveFinalSubject(selectedSubjectId, customSubject).isNotBlank()
    }
}
