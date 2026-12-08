package com.clinic.queuemanager.dto;

import java.time.LocalDate;

public record MedicineReminderResponse(
        Long medicineId,
        Long prescriptionId,
        String medicineName,
        String dosageInstructions,
        String doctorName,
        int dailyDoses,
        int totalTabletsGiven,
        int tabletsRemaining,
        LocalDate startDate,
        LocalDate courseEndDate,
        LocalDate runOutDate,
        int supplyDays,
        int durationDays,
        int daysLeft,
        boolean needsRefill,
        Status status,
        String message) {

    public enum Status { NOT_STARTED, ACTIVE, REFILL_DUE, COURSE_ENDING, COMPLETED }
}
