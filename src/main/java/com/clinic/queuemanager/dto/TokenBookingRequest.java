package com.clinic.queuemanager.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;


public record TokenBookingRequest(
        @NotNull Long sessionId,
        String patientEmail,
        @Size(max = 255) String symptoms) {
}
