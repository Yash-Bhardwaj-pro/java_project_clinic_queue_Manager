package com.clinic.queuemanager.controller;

import com.clinic.queuemanager.dto.RegisterRequest;
import com.clinic.queuemanager.entity.DoctorProfile;
import com.clinic.queuemanager.entity.UserAccount;
import com.clinic.queuemanager.repository.DoctorProfileRepository;
import com.clinic.queuemanager.repository.UserAccountRepository;
import com.clinic.queuemanager.service.CurrentUserService;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserAccountRepository userRepository;
    private final DoctorProfileRepository doctorRepository;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUserService currentUser;
    private final String staffCode;

    public AuthController(UserAccountRepository userRepository,
                          DoctorProfileRepository doctorRepository,
                          PasswordEncoder passwordEncoder,
                          CurrentUserService currentUser,
                          @Value("${clinic.staff-code}") String staffCode) {
        this.userRepository = userRepository;
        this.doctorRepository = doctorRepository;
        this.passwordEncoder = passwordEncoder;
        this.currentUser = currentUser;
        this.staffCode = staffCode;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Object> register(@Valid @RequestBody RegisterRequest req) {
        UserAccount.Role role = req.role() == null ? UserAccount.Role.PATIENT : req.role();
        if (role != UserAccount.Role.PATIENT && !staffCode.equals(req.staffCode())) {
            throw new IllegalArgumentException("Invalid staff registration code");
        }
        String email = req.email().trim().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Email already registered");
        }

        UserAccount user = new UserAccount();
        user.setFullName(req.fullName().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setPhone(req.phone());
        user.setRole(role);
        user = userRepository.save(user);

        DoctorProfile profile = null;
        if (role == UserAccount.Role.DOCTOR) {
            profile = new DoctorProfile();
            profile.setUser(user);
            profile.setSpecialization(req.specialization() == null || req.specialization().isBlank()
                    ? "General Physician" : req.specialization().trim());
            profile.setQualification(req.qualification());
            profile.setRoomNumber(req.roomNumber());
            profile = doctorRepository.save(profile);
        }
        return view(user, profile);
    }

    
    @GetMapping("/me")
    public Map<String, Object> me(Authentication authentication) {
        UserAccount user = currentUser.get(authentication);
        DoctorProfile profile = user.getRole() == UserAccount.Role.DOCTOR
                ? doctorRepository.findByUserId(user.getId()).orElse(null) : null;
        return view(user, profile);
    }

    private Map<String, Object> view(UserAccount u, DoctorProfile doctor) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", u.getId());
        map.put("fullName", u.getFullName());
        map.put("email", u.getEmail());
        map.put("phone", u.getPhone());
        map.put("role", u.getRole());
        if (doctor != null) {
            map.put("doctorId", doctor.getId());
            map.put("specialization", doctor.getSpecialization());
        }
        return map;
    }
}
