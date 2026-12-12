package com.example.data.local.mapper

import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.data.local.entity.AttendanceEntity
import com.example.data.local.entity.ExamEntity
import com.example.data.local.entity.GradeEntity
import com.example.data.local.entity.GradeMonthlyFeeEntity
import com.example.data.local.entity.GroupDayEntity
import com.example.data.local.entity.GroupEntity
import com.example.data.local.entity.HomeworkEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.PaymentTransactionEntity
import com.example.core.model.PaymentTransaction
import com.example.data.local.entity.RecitationEntity
import com.example.data.local.entity.StudentEntity

fun Student.toEntity(): StudentEntity = StudentEntity(
    studentId = studentId,
    studentCode = studentCode,
    fullName = fullName,
    gradeId = gradeId,
    parentPhone = parentPhone,
    hasWhatsApp = hasWhatsApp,
    alternativePhone = alternativePhone,
    teacherId = teacherId.orEmpty(),
    groupId = groupId,
    deletedAt = deletedAt,
    createdAtRaw = createdAtRaw,
    updatedAtRaw = updatedAtRaw,
    createdAt = createdAt
)

fun StudentEntity.toDomain(): Student = Student(
    studentId = studentId,
    studentCode = studentCode,
    fullName = fullName,
    gradeId = gradeId,
    parentPhone = parentPhone,
    hasWhatsApp = hasWhatsApp,
    alternativePhone = alternativePhone,
    teacherId = teacherId,
    groupId = groupId,
    deletedAt = deletedAt,
    createdAtRaw = createdAtRaw,
    updatedAtRaw = updatedAtRaw
)

fun Group.toEntity(): GroupEntity = GroupEntity(
    id = id,
    teacherId = teacherId,
    gradeId = gradeId,
    name = name,
    active = active,
    startTime = startTime,
    endTime = endTime,
    capacity = capacity,
    location = location,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun GroupEntity.toDomain(): Group = Group(
    id = id,
    teacherId = teacherId,
    gradeId = gradeId,
    name = name,
    active = active,
    startTime = startTime,
    endTime = endTime,
    capacity = capacity,
    location = location,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun GroupDay.toEntity(): GroupDayEntity = GroupDayEntity(
    teacherId = teacherId,
    groupId = groupId,
    dayOfWeek = com.example.core.model.GroupDayMapper.toCanonicalEnglishOrNull(dayOfWeek) ?: dayOfWeek.trim()
)

fun GroupDayEntity.toDomain(): GroupDay = GroupDay(
    teacherId = teacherId,
    groupId = groupId,
    dayOfWeek = com.example.core.model.GroupDayMapper.toCanonicalEnglishOrNull(dayOfWeek) ?: dayOfWeek.trim()
)

fun Attendance.toEntity(): AttendanceEntity = AttendanceEntity(
    attendanceId = attendanceId.ifBlank { "${studentId}_${date}" },
    studentId = studentId,
    teacherId = teacherId,
    groupId = groupId,
    date = date,
    status = status.name,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun AttendanceEntity.toDomain(): Attendance = Attendance(
    attendanceId = attendanceId,
    studentId = studentId,
    teacherId = teacherId,
    groupId = groupId,
    date = date,
    status = AttendanceStatus.fromString(status),
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun LessonPayment.toEntity(): PaymentEntity = PaymentEntity(
    paymentId = paymentId.ifBlank { "${studentId}_${year}_${month}" },
    studentId = studentId,
    teacherId = teacherId,
    year = year,
    month = month,
    amount = amount,
    paidAmount = paidAmount,
    isPaid = isPaid,
    paidAt = paidAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun PaymentEntity.toDomain(): LessonPayment = LessonPayment(
    paymentId = paymentId,
    studentId = studentId,
    teacherId = teacherId,
    year = year,
    month = month,
    amount = amount,
    paidAmount = paidAmount,
    isPaid = isPaid,
    paidAt = paidAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun Grade.toEntity(): GradeEntity = GradeEntity(
    id = id,
    teacherId = teacherId.orEmpty(),
    name = name,
    displayOrder = displayOrder,
    studentCount = studentCount
)

fun GradeEntity.toDomain(): Grade = Grade(
    id = id,
    name = name,
    displayOrder = displayOrder,
    studentCount = studentCount,
    teacherId = teacherId
)

fun Exam.toEntity(): ExamEntity = ExamEntity(
    examId = examId,
    studentId = studentId,
    teacherId = teacherId,
    date = date,
    examName = examName,
    subject = subject,
    score = score,
    maxScore = maxScore,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun ExamEntity.toDomain(): Exam = Exam(
    examId = examId,
    studentId = studentId,
    teacherId = teacherId,
    date = date,
    examName = examName,
    subject = subject,
    score = score,
    maxScore = maxScore,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun Recitation.toEntity(): RecitationEntity = RecitationEntity(
    recitationId = recitationId,
    studentId = studentId,
    teacherId = teacherId,
    date = date,
    title = title,
    content = content,
    score = score,
    maxScore = maxScore,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun RecitationEntity.toDomain(): Recitation = Recitation(
    recitationId = recitationId,
    studentId = studentId,
    teacherId = teacherId,
    date = date,
    title = title,
    content = content,
    score = score,
    maxScore = maxScore,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun Homework.toEntity(): HomeworkEntity = HomeworkEntity(
    homeworkId = homeworkId,
    studentId = studentId,
    teacherId = teacherId,
    date = date,
    title = title,
    status = status.name,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun HomeworkEntity.toDomain(): Homework = Homework(
    homeworkId = homeworkId,
    studentId = studentId,
    teacherId = teacherId,
    date = date,
    title = title,
    status = HomeworkStatus.fromString(status),
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun PaymentTransaction.toEntity(): PaymentTransactionEntity = PaymentTransactionEntity(
    transactionId = transactionId,
    teacherId = teacherId,
    studentId = studentId,
    monthlyPaymentId = monthlyPaymentId,
    year = year,
    month = month,
    amount = amount,
    paymentMethod = paymentMethod,
    note = note,
    idempotencyKey = idempotencyKey,
    paidAt = paidAt,
    createdAt = createdAt
)

fun PaymentTransactionEntity.toDomain(): PaymentTransaction = PaymentTransaction(
    transactionId = transactionId,
    teacherId = teacherId,
    studentId = studentId,
    monthlyPaymentId = monthlyPaymentId,
    year = year,
    month = month,
    amount = amount,
    paymentMethod = paymentMethod,
    note = note,
    idempotencyKey = idempotencyKey,
    paidAt = paidAt,
    createdAt = createdAt
)

fun GradeMonthlyFee.toEntity(): GradeMonthlyFeeEntity = GradeMonthlyFeeEntity(
    teacherId = teacherId,
    gradeId = gradeId,
    organizationId = organizationId,
    monthlyFee = monthlyFee,
    syncStatus = syncStatus.name,
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun GradeMonthlyFeeEntity.toDomain(): GradeMonthlyFee = GradeMonthlyFee(
    teacherId = teacherId,
    gradeId = gradeId,
    organizationId = organizationId,
    monthlyFee = monthlyFee,
    syncStatus = GradeMonthlyFeeSyncStatus.fromRaw(syncStatus),
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt
)

