package com.example.data.repository

internal fun Throwable.isScheduleConflict(): Boolean {
    val messages = generateSequence(this) { it.cause }
        .take(8)
        .mapNotNull { it.message }
        .joinToString(" ")
    return messages.contains("23P01", ignoreCase = true) ||
        messages.contains("Schedule conflict", ignoreCase = true) ||
        messages.contains("schedule_conflict", ignoreCase = true)
}

internal fun Throwable.toArabicScheduleConflictException(): IllegalStateException =
    IllegalStateException(
        "هذا الموعد يتعارض مع موعد مجموعة أو حصة أخرى. غيّر اليوم أو الوقت ثم حاول الحفظ مرة أخرى.",
        this
    )
