package com.hdr.backend.service;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.hdr.backend.dto.AuthData.AuthResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.AuthData.LoginRequest;
import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.hdr.backend.dto.User;
import com.hdr.backend.repository.UserRepository;
import com.hdr.backend.repository.UserRepository.UserAuth;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,32}$");

    private final UserRepository users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String secret;
    private final int expirationHours;

    public AuthService(UserRepository users,
                       @Value("${app.jwt.secret}") String secret,
                       @Value("${app.jwt.expiration-hours:24}") int expirationHours) {
        this.users = users;
        this.secret = secret;
        this.expirationHours = expirationHours;
    }

    public User register(RegisterRequest request) {
        String username = request == null || request.username() == null ? "" : request.username().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        if (!USERNAME.matcher(username).matches())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名为 3–32 位字母、数字或下划线");
        if (password.length() < 6 || password.length() > 64)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码长度需为 6–64 位");
        String nickname = request.nickname() == null || request.nickname().isBlank() ? null : request.nickname().trim();
        if (nickname != null && nickname.length() > 32)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "昵称不能超过 32 个字符");
        if (users.findByUsernameForAuth(username) != null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在");
        try {
            return users.insert(username, encoder.encode(password), nickname);
        } catch (DataAccessException e) {
            if (String.valueOf(e.getMessage()).contains("UNIQUE"))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在");
            throw e;
        }
    }

    public AuthResponse login(LoginRequest request) {
        String username = request == null || request.username() == null ? "" : request.username().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        if (username.isBlank() || password.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入用户名和密码");
        UserAuth user = users.findByUsernameForAuth(username);
        if (user == null || user.deleted() != 0)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        if (!encoder.matches(password, user.passwordHash()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        if (user.status() != 1)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "账号已停用");
        Instant now = Instant.now();
        String token = JWT.create()
                .withIssuer("hdr-console")
                .withSubject(user.username())
                .withClaim("uid", user.id())
                .withClaim("role", user.role())
                .withIssuedAt(Date.from(now))
                .withExpiresAt(Date.from(now.plus(Duration.ofHours(expirationHours))))
                .sign(Algorithm.HMAC256(secret));
        AuthUserInfo info = new AuthUserInfo(user.id(), user.username(), user.nickname(), user.role());
        return new AuthResponse(token, "Bearer", info);
    }
}
