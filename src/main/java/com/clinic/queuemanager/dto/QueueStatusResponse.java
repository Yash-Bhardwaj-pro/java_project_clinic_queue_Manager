package com.clinic.queuemanager.dto;

import com.clinic.queuemanager.entity.AppointmentToken;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public record QueueStatusResponse(
        Long sessionId,
        String doctorName,
        String specialization,
        String roomNumber,
        LocalDate sessionDate,
        LocalTime startTime,
        LocalTime endTime,
        String sessionStatus,
        int maxTokens,
        int tokensIssued,
        Integer currentlyServing,
        int waitingCount,
        int completedCount,
        int noShowCount,
        int cancelledCount,
        double averageMinutesPerPatient,
        List<Entry> entries) {

    
    public record Entry(
            Long tokenId,
            Long sessionId,
            String doctorName,
            LocalDate sessionDate,
            int tokenNumber,
            AppointmentToken.Status status,
            String patientName,
            String symptoms,
            int tokensAhead,
            Integer estimatedWaitMinutes,
            LocalDateTime estimatedTime,
            boolean mine) {
    }
}
