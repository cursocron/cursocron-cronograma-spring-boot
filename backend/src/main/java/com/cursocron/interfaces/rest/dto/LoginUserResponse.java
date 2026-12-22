package com.cursocron.interfaces.rest.dto;

import java.util.List;
import java.util.UUID;

public record LoginUserResponse(
        UUID id,
        String name,
        String email,
        List<String> roles
) {}
