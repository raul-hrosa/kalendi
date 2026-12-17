package com.rhrosa.automation.invites;

public record AcceptInviteResponse(boolean ok, String email, InvitePurpose purpose) {
}
