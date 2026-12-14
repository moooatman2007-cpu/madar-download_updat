package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StudentLinkInvitation(
    @SerialName("invitation_id") val invitationId: String,
    @SerialName("invite_code") val inviteCode: String,
    @SerialName("expires_at") val expiresAt: String,
)
