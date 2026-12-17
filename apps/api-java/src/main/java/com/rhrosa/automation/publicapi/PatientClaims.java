package com.rhrosa.automation.publicapi;

import java.util.UUID;

/** Quem é o paciente na área dele: por psicólogo e por e-mail, sem conta nem senha. */
record PatientClaims(UUID tenantId, String email) {
}
