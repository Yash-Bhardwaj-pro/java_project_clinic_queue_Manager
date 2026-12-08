package com.clinic.queuemanager.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;


public record SessionRequest(
        Long doctorId,
        @NotNull LocalDate sessionDate,
        @NotNull LocalTime startTime,
        @NotNull LocalTime endTime,
        @NotNull @Min(1) @Max(120) Integer avgMinutesPerPatient,
        @NotNull @Min(1) @Max(500) Integer maxTokens) {
}
