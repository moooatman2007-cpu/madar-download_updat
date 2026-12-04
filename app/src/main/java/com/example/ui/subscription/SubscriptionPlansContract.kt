package com.example.ui.subscription

import com.example.core.config.PaymentSupportConfig
import com.example.core.model.SubscriptionPlan
import com.example.core.model.TeacherSubscription
import com.example.core.model.TeacherSubscriptionRequest

sealed interface ReceiptUploadState {
    data object Idle : ReceiptUploadState

    data class Selected(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val cacheFilePath: String? = null,
        val selectedUriString: String? = null,
        val previewBytes: ByteArray? = null
    ) : ReceiptUploadState {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Selected) return false
            return displayName == other.displayName &&
                mimeType == other.mimeType &&
                sizeBytes == other.sizeBytes &&
                cacheFilePath == other.cacheFilePath &&
                selectedUriString == other.selectedUriString &&
                previewBytes.contentEquals(other.previewBytes)
        }

        override fun hashCode(): Int {
            var result = displayName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + sizeBytes.hashCode()
            result = 31 * result + (cacheFilePath?.hashCode() ?: 0)
            result = 31 * result + (selectedUriString?.hashCode() ?: 0)
            result = 31 * result + (previewBytes?.contentHashCode() ?: 0)
            return result
        }
    }

    data class Uploading(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val cacheFilePath: String? = null,
        val selectedUriString: String? = null,
        val previewBytes: ByteArray? = null
    ) : ReceiptUploadState {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Uploading) return false
            return displayName == other.displayName &&
                mimeType == other.mimeType &&
                sizeBytes == other.sizeBytes &&
                cacheFilePath == other.cacheFilePath &&
                selectedUriString == other.selectedUriString &&
                previewBytes.contentEquals(other.previewBytes)
        }

        override fun hashCode(): Int {
            var result = displayName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + sizeBytes.hashCode()
            result = 31 * result + (cacheFilePath?.hashCode() ?: 0)
            result = 31 * result + (selectedUriString?.hashCode() ?: 0)
            result = 31 * result + (previewBytes?.contentHashCode() ?: 0)
            return result
        }
    }

    data class Uploaded(
        val displayName: String,
        val storageFileName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val storagePath: String,
        val cacheFilePath: String? = null,
        val selectedUriString: String? = null,
        val previewBytes: ByteArray? = null
    ) : ReceiptUploadState {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Uploaded) return false
            return displayName == other.displayName &&
                storageFileName == other.storageFileName &&
                mimeType == other.mimeType &&
                sizeBytes == other.sizeBytes &&
                storagePath == other.storagePath &&
                cacheFilePath == other.cacheFilePath &&
                selectedUriString == other.selectedUriString &&
                previewBytes.contentEquals(other.previewBytes)
        }

        override fun hashCode(): Int {
            var result = displayName.hashCode()
            result = 31 * result + storageFileName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + sizeBytes.hashCode()
            result = 31 * result + storagePath.hashCode()
            result = 31 * result + (cacheFilePath?.hashCode() ?: 0)
            result = 31 * result + (selectedUriString?.hashCode() ?: 0)
            result = 31 * result + (previewBytes?.contentHashCode() ?: 0)
            return result
        }
    }

    data class Failed(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val errorMessage: String,
        val cacheFilePath: String? = null,
        val selectedUriString: String? = null,
        val previewBytes: ByteArray? = null,
        val canRetryUpload: Boolean = true
    ) : ReceiptUploadState {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Failed) return false
            return displayName == other.displayName &&
                mimeType == other.mimeType &&
                sizeBytes == other.sizeBytes &&
                errorMessage == other.errorMessage &&
                cacheFilePath == other.cacheFilePath &&
                selectedUriString == other.selectedUriString &&
                canRetryUpload == other.canRetryUpload &&
                previewBytes.contentEquals(other.previewBytes)
        }

        override fun hashCode(): Int {
            var result = displayName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + sizeBytes.hashCode()
            result = 31 * result + errorMessage.hashCode()
            result = 31 * result + (cacheFilePath?.hashCode() ?: 0)
            result = 31 * result + (selectedUriString?.hashCode() ?: 0)
            result = 31 * result + canRetryUpload.hashCode()
            result = 31 * result + (previewBytes?.contentHashCode() ?: 0)
            return result
        }
    }
}

data class SubmittedSubscriptionConfirmation(
    val requestId: String?,
    val planName: String,
    val billingPeriod: String,
    val durationDays: Int,
    val price: Double,
    val isFree: Boolean,
    val payerPhone: String,
    val transferReference: String?,
    val teacherName: String,
    val teacherRegisteredPhone: String?,
    val receiptCachePath: String?,
    val receiptMimeType: String?,
    val receiptFileName: String?
)

data class SubscriptionPlansUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val transferNumber: String = PaymentSupportConfig.TRANSFER_NUMBER,
    val plans: List<SubscriptionPlan> = emptyList(),
    val teacherId: String? = null,
    val teacherName: String = "",
    val teacherPhone: String? = null,
    val currentPlanId: String? = null,
    val currentPlan: SubscriptionPlan? = null,
    val subscriptionStatus: String? = null,
    val subscriptionEndDate: String? = null,
    val currentSubscription: TeacherSubscription? = null,
    val pendingRequest: TeacherSubscriptionRequest? = null,
    val requestHistory: List<TeacherSubscriptionRequest> = emptyList(),
    val selectedPlan: SubscriptionPlan? = null,
    val selectedBillingPeriod: String = "monthly",
    val payerPhone: String = "",
    val transferReference: String = "",
    val receiptUploadState: ReceiptUploadState = ReceiptUploadState.Idle,
    val isSubmitting: Boolean = false,
    val submitErrorMessage: String? = null,
    val submittedConfirmation: SubmittedSubscriptionConfirmation? = null
) {
    val hasPendingRequest: Boolean get() = pendingRequest != null

    val isSelectedPlanFree: Boolean
        get() = selectedPlan?.let { it.code == "free" || it.monthlyPrice <= 0.0 } ?: false

    val selectedPlanPrice: Double?
        get() = selectedPlan?.let { plan ->
            if (plan.code == "free" || plan.monthlyPrice <= 0.0) {
                0.0
            } else if (selectedBillingPeriod == "annual") {
                plan.monthlyPrice * 10.0
            } else {
                plan.monthlyPrice
            }
        }

    val selectedPlanDurationDays: Int?
        get() = selectedPlan?.let {
            if (selectedBillingPeriod == "annual") 365 else 30
        }

    val isReceiptUploaded: Boolean
        get() = receiptUploadState.let {
            it is ReceiptUploadState.Uploaded && it.storagePath.isNotBlank()
        }

    val canSubmitRequest: Boolean
        get() = selectedPlan != null &&
            !hasPendingRequest &&
            !isSubmitting &&
            (isSelectedPlanFree || isReceiptUploaded)
}
