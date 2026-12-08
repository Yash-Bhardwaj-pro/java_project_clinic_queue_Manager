package com.clinic.queuemanager.controller;

import com.clinic.queuemanager.dto.QueueStatusResponse;
import com.clinic.queuemanager.dto.TokenBookingRequest;
import com.clinic.queuemanager.entity.AppointmentToken;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.exception.ResourceNotFoundException;
import com.clinic.queuemanager.repository.UserAccountRepository;
import com.clinic.queuemanager.service.CurrentUserService;
import com.clinic.queuemanager.service.QueueWaitTimeService;
import com.clinic.queuemanager.service.TokenAllocationService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/queue")
public class AppointmentQueueController {

    private final TokenAllocationService allocationService;
    private final QueueWaitTimeService waitTimeService;
    private final CurrentUserService currentUser;
    private final UserAccountRepository userRepository;

    public AppointmentQueueController(TokenAllocationService allocationService,
                                      QueueWaitTimeService waitTimeService,
                                      CurrentUserService currentUser,
                                      UserAccountRepository userRepository) {
        this.allocationService = allocationService;
        this.waitTimeService = waitTimeService;
        this.currentUser = currentUser;
        this.userRepository = userRepository;
    }

    
    @PostMapping("/book")
    @PreAuthorize("hasAnyRole('PATIENT','RECEPTIONIST')")
    @ResponseStatus(HttpStatus.CREATED)
    public QueueStatusResponse.Entry book(@Valid @RequestBody TokenBookingRequest req, Authentication auth) {
        UserAccount actor = currentUser.get(auth);
        UserAccount patient = actor;
        if (actor.getRole() == UserAccount.Role.RECEPTIONIST) {
            if (req.patientEmail() == null || req.patientEmail().isBlank()) {
                throw new IllegalArgumentException("patientEmail is required when booking for a patient");
            }
            String email = req.patientEmail().trim().toLowerCase();
            patient = userRepository.findByEmail(email)
                    .filter(u -> u.getRole() == UserAccount.Role.PATIENT)
                    .orElseThrow(() -> new ResourceNotFoundException("No patient account found for " + email));
        }
        AppointmentToken token = allocationService.bookToken(req.sessionId(), patient, req.symptoms());
        return waitTimeService.entryForToken(token.getId(), actor.getId(), isStaff(actor));
    }

    
    @GetMapping("/sessions/{sessionId}")
    public QueueStatusResponse status(@PathVariable Long sessionId, Authentication auth) {
        UserAccount actor = currentUser.get(auth);
        return waitTimeService.buildStatus(sessionId, actor.getId(), isStaff(actor));
    }

    @GetMapping("/my-tokens")
    @PreAuthorize("hasRole('PATIENT')")
    public List<QueueStatusResponse.Entry> myTokens(Authentication auth) {
        return waitTimeService.myTokens(currentUser.get(auth).getId());
    }

    @PostMapping("/sessions/{sessionId}/call-next")
    @PreAuthorize("hasAnyRole('DOCTOR','RECEPTIONIST')")
    public QueueStatusResponse.Entry callNext(@PathVariable Long sessionId, Authentication auth) {
        UserAccount actor = currentUser.get(auth);
        AppointmentToken token = allocationService.callNext(sessionId);
        return waitTimeService.entryForToken(token.getId(), actor.getId(), true);
    }

    @PostMapping("/tokens/{tokenId}/complete")
    @PreAuthorize("hasAnyRole('DOCTOR','RECEPTIONIST')")
    public QueueStatusResponse.Entry complete(@PathVariable Long tokenId, Authentication auth) {
        UserAccount actor = currentUser.get(auth);
        AppointmentToken token = allocationService.complete(tokenId);
        return waitTimeService.entryForToken(token.getId(), actor.getId(), true);
    }

    @PostMapping("/tokens/{tokenId}/no-show")
    @PreAuthorize("hasAnyRole('DOCTOR','RECEPTIONIST')")
    public QueueStatusResponse.Entry noShow(@PathVariable Long tokenId, Authentication auth) {
        UserAccount actor = currentUser.get(auth);
        AppointmentToken token = allocationService.markNoShow(tokenId);
        return waitTimeService.entryForToken(token.getId(), actor.getId(), true);
    }

    
    @PostMapping("/tokens/{tokenId}/cancel")
    public QueueStatusResponse.Entry cancel(@PathVariable Long tokenId, Authentication auth) {
        UserAccount actor = currentUser.get(auth);
        AppointmentToken token = allocationService.cancel(tokenId, actor);
        return waitTimeService.entryForToken(token.getId(), actor.getId(), isStaff(actor));
    }

    private boolean isStaff(UserAccount user) {
        return user.getRole() != UserAccount.Role.PATIENT;
    }
}
