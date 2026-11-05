package com.hdr.backend.controller;

import com.hdr.backend.common.ApiResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.service.AuthService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final AuthService auth;
    public UserController(AuthService auth) { this.auth = auth; }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> deactivate(@RequestAttribute("authUser") AuthUserInfo actor, @PathVariable long id) {
        auth.deactivateOrdinaryUser(actor, id);
        return new ApiResponse<>(200, "普通用户已注销", false, null);
    }
}
