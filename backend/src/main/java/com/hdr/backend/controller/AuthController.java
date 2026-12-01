package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.LoginRequest;
import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.AuthData.ChangePasswordRequest;
import com.hdr.backend.dto.AuthData.DeactivateRequest;
import com.hdr.backend.dto.AuthData.UpdateProfileRequest;
import com.hdr.backend.service.AuthService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    public ApiResponse<?> register(@RequestBody RegisterRequest request) {
        return new ApiResponse<>(200, "注册成功", false, auth.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<?> login(@RequestBody LoginRequest request) {
        return new ApiResponse<>(200, "登录成功", false, auth.login(request));
    }

    @GetMapping("/me")
    public ApiResponse<?> me(@RequestAttribute("authUser") AuthUserInfo user) {
        return new ApiResponse<>(200, "当前用户", false, user);
    }

    @PostMapping("/password")
    public ApiResponse<?> password(@RequestAttribute("authUser") AuthUserInfo user, @RequestBody ChangePasswordRequest request) {
        auth.changePassword(user.id(), request);
        return new ApiResponse<>(200, "密码修改成功，请重新登录", false, null);
    }

    @PutMapping("/profile")
    public ApiResponse<?> profile(@RequestAttribute("authUser") AuthUserInfo user, @RequestBody UpdateProfileRequest request) {
        return new ApiResponse<>(200, "个人资料已更新", false, auth.updateProfile(user.id(), request));
    }

    @PostMapping("/deactivate")
    public ApiResponse<?> deactivate(@RequestAttribute("authUser") AuthUserInfo user, @RequestBody DeactivateRequest request) {
        auth.deactivateSelf(user.id(), request);
        return new ApiResponse<>(200, "账号已注销", false, null);
    }
}
