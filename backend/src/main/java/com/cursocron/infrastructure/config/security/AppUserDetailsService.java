package com.cursocron.infrastructure.config.security;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cursocron.infrastructure.persistence.entity.AppUserEntity;
import com.cursocron.infrastructure.persistence.repository.AppUserJpaRepository;

import lombok.AllArgsConstructor;

@Service
@AllArgsConstructor
public class AppUserDetailsService implements UserDetailsService {

    private final AppUserJpaRepository appUserJpaRepository;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {

        String errorMessage = "E-mail não encontrado";
        if (username == null || username.isBlank()) {
            throw new UsernameNotFoundException(errorMessage);
        }
        AppUserEntity user = appUserJpaRepository.findByEmailIgnoreCase(username)
                .orElseThrow(() -> new UsernameNotFoundException(errorMessage));

        return new AuthenticatedUserPrincipal(
                user.getId(),
                user.getEmail(),
                user.getPasswordHash(),
                user.isEnabled());
    }

}
