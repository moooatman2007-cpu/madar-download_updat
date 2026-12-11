package com.example.ui.payments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDark

private data class PaymentMethodOption(
    val key: String,
    val label: String,
    val icon: ImageVector
)

private val paymentMethodOptions = listOf(
    PaymentMethodOption("cash", "نقدي", Icons.Default.Payments),
    PaymentMethodOption("bank_transfer", "تحويل بنكي", Icons.Default.AccountBalance),
    PaymentMethodOption("mobile_wallet", "محفظة إلكترونية", Icons.Default.AccountBalanceWallet),
    PaymentMethodOption("other", "أخرى", Icons.Default.MoreHoriz)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordPaymentBottomSheet(
    row: PaymentCollectionRow,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double?, String, String?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 36.dp,
                height = 4.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )
        },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !busy)
    ) {
        RecordPaymentSheetContent(
            row = row,
            busy = busy,
            onDismiss = onDismiss,
            onConfirm = onConfirm
        )
    }
}

@Composable
internal fun RecordPaymentSheetContent(
    row: PaymentCollectionRow,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double?, String, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var amountText by remember(row.student.studentId) { mutableStateOf("") }
    var method by remember(row.student.studentId) { mutableStateOf("cash") }
    var note by remember(row.student.studentId) { mutableStateOf("") }

    val normalized = amountText.trim().replace(',', '.')
    val parsedAmount = if (normalized.isEmpty()) null else normalized.toDoubleOrNull()
    val inlineError: String? = when {
        normalized.isEmpty() -> null
        parsedAmount == null || !parsedAmount.isFinite() -> "أدخل مبلغًا رقميًا صحيحًا."
        parsedAmount <= 0.0 -> "يجب أن يكون المبلغ أكبر من صفر."
        parsedAmount > row.remainingAmount + 0.0001 ->
            "المبلغ المكتوب أكبر من المتبقي الحالي (${formatMoneyPlain(row.remainingAmount)} ج.م)."
        else -> null
    }
    val isValid = row.remainingAmount > 0.0001 && inlineError == null
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val remainingAccent = if (isDark) AmberWarningDark else AmberWarning

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        val isCompactWidth = maxWidth < 350.dp
        val maxSheetHeight = if (maxHeight < 560.dp) maxHeight * 0.96f else maxHeight * 0.85f

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .align(Alignment.BottomCenter)
                .heightIn(max = maxSheetHeight)
                .testTag("record_payment_sheet_container")
        ) {
            // 1. Clean compact header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 0.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "تسجيل دفعة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = row.student.fullName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { if (!busy) onDismiss() },
                    enabled = !busy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("record_payment_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "إغلاق",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 2. Scrollable form body (keeps sticky confirm actions always visible above IME)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Compact student account summary card
                StudentAccountSummaryCard(
                    dueAmount = row.dueAmount,
                    paidAmount = row.paidAmount,
                    remainingAmount = row.remainingAmount,
                    remainingAccent = remainingAccent,
                    isCompactWidth = isCompactWidth
                )

                // Hero amount input section
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = "المبلغ المستلم الآن",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        placeholder = {
                            Text(
                                text = "اكتب المبلغ",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                        },
                        trailingIcon = {
                            Text(
                                text = "ج.م",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        },
                        textStyle = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        isError = inlineError != null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next
                        ),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .testTag("record_payment_amount_input")
                    )

                    Text(
                        text = inlineError ?: "اتركه فارغًا لتحصيل كامل المبلغ المتبقي.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (inlineError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    // Compact quick-fill full remaining action (does NOT auto-confirm)
                    TextButton(
                        onClick = { amountText = formatMoneyPlain(row.remainingAmount) },
                        enabled = !busy && row.remainingAmount > 0.0001,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("collect_full_remaining_btn")
                    ) {
                        Text(
                            text = "تحصيل كامل المتبقي · ${formatMoneyPlain(row.remainingAmount)} ج.م",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Sleek payment method selector (balanced 2x2 grid on phones, single row on wide tablets)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "طريقة الدفع",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val rows = paymentMethodOptions.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        rows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { option ->
                                    val selected = method == option.key
                                    FilterChip(
                                        selected = selected,
                                        onClick = { if (!busy) method = option.key },
                                        enabled = !busy,
                                        label = {
                                            Text(
                                                text = option.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (selected) Icons.Default.Check else option.icon,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = !busy,
                                            selected = selected,
                                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                                            selectedBorderWidth = 1.5.dp
                                        ),
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("payment_method_chip_${option.key}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact optional notes field
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("ملاحظات (اختياري)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .testTag("record_payment_note_input")
                )
            }

            // 3. Sticky bottom footer
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Button(
                    onClick = { onConfirm(parsedAmount, method, note.trim().ifBlank { null }) },
                    enabled = !busy && isValid,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("record_payment_confirm_btn")
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = "تأكيد الدفع",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("record_payment_cancel_btn")
                ) {
                    Text(
                        text = "إلغاء",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StudentAccountSummaryCard(
    dueAmount: Double,
    paidAmount: Double,
    remainingAmount: Double,
    remainingAccent: Color,
    isCompactWidth: Boolean
) {
    val numberFontSize = if (isCompactWidth) 15.sp else 18.sp
    val currencyFontSize = if (isCompactWidth) 10.sp else 11.sp
    val cardPaddingH = if (isCompactWidth) 8.dp else 12.dp

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("record_payment_summary_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = cardPaddingH, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SummaryMetricColumn(
                label = "المستحق",
                amount = dueAmount,
                valueColor = MaterialTheme.colorScheme.onSurface,
                numberFontSize = numberFontSize,
                currencyFontSize = currencyFontSize,
                modifier = Modifier
                    .weight(1f)
                    .testTag("summary_due_metric")
            )
            VerticalDivider(
                modifier = Modifier.height(34.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            SummaryMetricColumn(
                label = "المدفوع",
                amount = paidAmount,
                valueColor = MaterialTheme.colorScheme.secondary,
                numberFontSize = numberFontSize,
                currencyFontSize = currencyFontSize,
                modifier = Modifier
                    .weight(1f)
                    .testTag("summary_paid_metric")
            )
            VerticalDivider(
                modifier = Modifier.height(34.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            SummaryMetricColumn(
                label = "المتبقي",
                amount = remainingAmount,
                valueColor = remainingAccent,
                numberFontSize = numberFontSize,
                currencyFontSize = currencyFontSize,
                modifier = Modifier
                    .weight(1f)
                    .testTag("summary_remaining_metric")
            )
        }
    }
}

@Composable
private fun SummaryMetricColumn(
    label: String,
    amount: Double,
    valueColor: Color,
    numberFontSize: TextUnit,
    currencyFontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(fontSize = numberFontSize, fontWeight = FontWeight.ExtraBold)) {
                    append(formatMoneyPlain(amount))
                }
                withStyle(SpanStyle(fontSize = currencyFontSize, fontWeight = FontWeight.Medium)) {
                    append(" ج.م")
                }
            },
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
