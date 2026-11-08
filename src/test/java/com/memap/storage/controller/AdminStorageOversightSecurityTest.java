package com.memap.storage.controller;

import com.memap.storage.service.impl.AdminStorageOversightService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringJUnitConfig(AdminStorageOversightSecurityTest.Config.class)
class AdminStorageOversightSecurityTest {
    @jakarta.annotation.Resource AdminStorageOversightController controller;
    @jakarta.annotation.Resource AdminStorageOversightService service;

    @Test
    void teacherCannotReadPlatformStorageOperations() {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_TEACHER"))));
        SecurityContextHolder.setContext(context);
        try {
            assertThatThrownBy(() -> controller.usage(null, null, 0, 20))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> controller.files(null, null, null, 50))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(service);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean AdminStorageOversightService service() { return mock(AdminStorageOversightService.class); }
        @Bean AdminStorageOversightController controller(AdminStorageOversightService service) {
            return new AdminStorageOversightController(service);
        }
    }
}
