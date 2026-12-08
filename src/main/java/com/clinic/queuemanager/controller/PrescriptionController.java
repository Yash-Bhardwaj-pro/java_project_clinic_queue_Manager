package com.clinic.queuemanager.controller;

import com.clinic.queuemanager.dto.MedicineReminderResponse;
import com.clinic.queuemanager.dto.PrescriptionRequest;
import com.clinic.queuemanager.service.CurrentUserService;
import com.clinic.queuemanager.service.MedicineReminderService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/prescriptions")
public class PrescriptionController {

    private final MedicineReminderService reminderService;
    private final CurrentUserService currentUser;

    public PrescriptionController(MedicineReminderService reminderService, CurrentUserService currentUser) {
        this.reminderService = reminderService;
        this.currentUser = currentUser;
    }

    
    @PostMapping
    @PreAuthorize("hasRole('DOCTOR')")
    @ResponseStatus(HttpStatus.CREATED)
    public MedicineReminderService.CreatedPrescription create(@Valid @RequestBody PrescriptionRequest req,
                                                              Authentication auth) {
        return reminderService.createPrescription(currentUser.get(auth), req);
    }

    
    @GetMapping("/my-medicines")
    @PreAuthorize("hasRole('PATIENT')")
    public List<MedicineReminderResponse> myMedicines(Authentication auth) {
        return reminderService.medicinesForPatient(currentUser.get(auth).getId());
    }

    @PostMapping("/reminders/run")
    @PreAuthorize("hasAnyRole('DOCTOR','RECEPTIONIST')")
    public Map<String, Integer> runReminders() {
        return Map.of("remindersSent", reminderService.sendDueRemindersToday());
    }
}
