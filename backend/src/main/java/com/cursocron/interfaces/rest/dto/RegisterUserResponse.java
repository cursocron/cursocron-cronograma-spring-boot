package com.cursocron.interfaces.rest.dto;

import java.util.UUID;

public record RegisterUserResponse(
        UUID id,
        String name,
        String email) {
}
