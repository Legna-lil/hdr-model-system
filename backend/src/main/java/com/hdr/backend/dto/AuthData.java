package com.hdr.backend.dto;

public final class AuthData {

    private AuthData() {}

    public record RegisterRequest(String username, String password, String nickname) {}

    public record LoginRequest(String username, String password) {}

    public record ChangePasswordRequest(String oldPassword, String newPassword) {}

    public record DeactivateRequest(String password) {}

    public record UpdateProfileRequest(String nickname) {}

    public record AuthUserInfo(long id, String username, String nickname, String role) {}

    public record AuthResponse(String token, String tokenType, AuthUserInfo user) {}
}
