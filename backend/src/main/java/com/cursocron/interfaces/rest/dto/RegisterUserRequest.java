package com.cursocron.interfaces.rest.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterUserRequest(
        @NotBlank(message = "Nome é obrigatório.") @Size(max = 255, message = "Nome deve ter no máximo 255 caracteres.") String name,

        @NotBlank(message = "E-mail é obrigatório.") @Email(message = "E-mail inválido.") @Size(max = 255, message = "E-mail deve ter no máximo 255 caracteres.") String email,

        @NotBlank(message = "Senha é obrigatória.") @Size(min = 8, max = 72, message = "Senha deve ter entre 8 e 72 caracteres.") String password) {

}
