package com.choueib.facturestock.invoice.service;

import com.choueib.facturestock.invoice.domain.AppUser;
import com.choueib.facturestock.invoice.dto.LoginRequest;
import com.choueib.facturestock.invoice.dto.LoginResponse;
import com.choueib.facturestock.invoice.repository.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(AppUserRepository appUserRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public LoginResponse login(LoginRequest request) {
        AppUser user = appUserRepository.findByUsername(request.username())
                .orElseThrow(this::wrongCredentials);
        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw wrongCredentials();
        }
        return new LoginResponse(jwtService.issueToken(user.getUsername()), user.getUsername());
    }

    private ResponseStatusException wrongCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong username or password");
    }
}
