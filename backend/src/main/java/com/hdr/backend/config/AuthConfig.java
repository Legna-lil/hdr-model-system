package com.hdr.backend.config;

import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class AuthConfig implements WebMvcConfigurer {
    private final AuthService auth;

    public AuthConfig(AuthService auth) { this.auth = auth; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                AuthUserInfo user = auth.authenticate(request.getHeader("Authorization"));
                request.setAttribute("authUser", user);
                if (request.getServletPath().equals("/api/users") && !user.role().equals("ADMIN"))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可访问用户管理");
                return true;
            }
        }).addPathPatterns("/api/**").excludePathPatterns("/api/health", "/api/auth/login", "/api/auth/register");
    }
}
