package com.clinic.queuemanager.dto;

import com.clinic.queuemanager.entity.UserAccount;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;


public record RegisterRequest(
        @NotBlank String fullName,
        @NotBlank @Email String email,
        @NotBlank @Size(min = 6, message = "password must be at least 6 characters") String password,
        String phone,
        UserAccount.Role role,
        String staffCode,
        String specialization,
        String qualification,
        String roomNumber) {
}
