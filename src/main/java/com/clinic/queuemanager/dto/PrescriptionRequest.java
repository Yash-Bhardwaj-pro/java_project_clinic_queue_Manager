package com.clinic.queuemanager.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record PrescriptionRequest(
        @NotNull Long tokenId,
        @Size(max = 1000) String notes,
        @NotEmpty @Valid List<MedicineItem> medicines) {

    public record MedicineItem(
            @NotBlank String medicineName,
            String dosageInstructions,
            @NotNull @Min(1) @Max(12) Integer dailyDoses,
            @NotNull @Min(1) Integer totalTabletsGiven,
            @NotNull @Min(1) @Max(365) Integer durationDays,
            LocalDate startDate) {
    }
}
