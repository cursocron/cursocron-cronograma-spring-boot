package com.cursocron.interfaces.rest;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.cursocron.application.usecase.AuthService;
import com.cursocron.interfaces.rest.dto.LoginUserRequest;
import com.cursocron.interfaces.rest.dto.LoginUserResponse;
import com.cursocron.interfaces.rest.dto.RegisterUserRequest;
import com.cursocron.interfaces.rest.dto.RegisterUserResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;


@RestController
@RequestMapping("/api/v1/auth")
@AllArgsConstructor
public class AuthController {
    private final AuthService authService;

    @PostMapping("register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterUserResponse register(@Valid @RequestBody RegisterUserRequest request) {
        RegisterUserResponse user = authService.register(request);
        return user;
    }

    @PostMapping("login")
    @ResponseStatus(HttpStatus.OK)
    public LoginUserResponse register(@Valid @RequestBody LoginUserRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        LoginUserResponse user = authService.login(request, httpRequest, httpResponse);
        return user;
    }

    @GetMapping("me")
    public LoginUserResponse currentUser(Authentication authentication) {
        return authService.currentUser(authentication.getName(), authentication.getAuthorities());
    }
    
}
