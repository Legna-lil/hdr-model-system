package com.hdr.backend.service;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.hdr.backend.dto.AuthData.AuthResponse;
import com.hdr.backend.dto.AuthData.AuthUserInfo;
import com.hdr.backend.dto.AuthData.LoginRequest;
import com.hdr.backend.dto.AuthData.RegisterRequest;
import com.hdr.backend.dto.AuthData.ChangePasswordRequest;
import com.hdr.backend.dto.AuthData.DeactivateRequest;
import com.hdr.backend.dto.AuthData.UpdateProfileRequest;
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
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.util.Base64;

@Service
public class AuthService {

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,32}$");

    private final UserRepository users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final Algorithm algorithm;
    private final int expirationHours;

    public AuthService(UserRepository users,
                       @Value("${app.jwt.secret}") String secret,
                       @Value("${app.jwt.expiration-hours:24}") int expirationHours) {
        this.users = users;
        if (secret.isBlank()) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            secret = Base64.getEncoder().encodeToString(bytes);
        }
        this.algorithm = Algorithm.HMAC256(secret);
        if (expirationHours < 1) throw new IllegalArgumentException("JWT 有效期必须为正数");
        this.expirationHours = expirationHours;
    }

    public User register(RegisterRequest request) {
        String username = request == null || request.username() == null ? "" : request.username().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        if (!USERNAME.matcher(username).matches())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名为 3–32 位字母、数字或下划线");
        validatePassword(password);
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
                .withClaim("credential", credentialTag(user))
                .withIssuedAt(Date.from(now))
                .withExpiresAt(Date.from(now.plus(Duration.ofHours(expirationHours))))
                .sign(algorithm);
        AuthUserInfo info = new AuthUserInfo(user.id(), user.username(), user.nickname(), user.role());
        return new AuthResponse(token, "Bearer", info);
    }

    public AuthUserInfo updateProfile(long userId, UpdateProfileRequest request) {
        String nickname = request == null || request.nickname() == null ? null : request.nickname().trim();
        if (nickname != null && nickname.isEmpty()) nickname = null;
        if (nickname != null && nickname.length() > 32)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "昵称不能超过 32 个字符");
        if (!users.updateNickname(userId, nickname))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号已失效，请重新登录");
        UserAuth user = users.findByIdForAuth(userId);
        if (user == null || user.deleted() != 0 || user.status() != 1)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号已失效，请重新登录");
        return new AuthUserInfo(user.id(), user.username(), user.nickname(), user.role());
    }

    public AuthUserInfo authenticate(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        Long id;
        String subject;
        String credential;
        try {
            var token = JWT.require(algorithm).withIssuer("hdr-console").build().verify(authorization.substring(7));
            id = token.getClaim("uid").asLong();
            subject = token.getSubject();
            credential = token.getClaim("credential").asString();
            if (id == null || subject == null || token.getExpiresAt() == null)
                throw new IllegalArgumentException("token 缺少必要字段");
        } catch (JWTVerificationException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "登录已过期或凭证无效，请重新登录");
        }
        UserAuth user = users.findByIdForAuth(id);
        if (user == null || user.deleted() != 0 || user.status() != 1 || !user.username().equals(subject))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号已失效，请重新登录");
        if (credential == null || !MessageDigest.isEqual(credentialTag(user).getBytes(StandardCharsets.UTF_8), credential.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "密码已更新，请重新登录");
        return new AuthUserInfo(user.id(), user.username(), user.nickname(), user.role());
    }

    public void changePassword(long userId, ChangePasswordRequest request) {
        String oldPassword = request == null || request.oldPassword() == null ? "" : request.oldPassword();
        String newPassword = request == null || request.newPassword() == null ? "" : request.newPassword();
        validatePassword(newPassword);
        if (oldPassword.isBlank() || oldPassword.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入有效的原密码");
        UserAuth user = users.findByIdForAuth(userId);
        if (user == null || user.deleted() != 0 || user.status() != 1)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号已失效，请重新登录");
        if (!encoder.matches(oldPassword, user.passwordHash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "原密码错误");
        if (oldPassword.equals(newPassword))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "新密码不能与原密码相同");
        if (!users.updatePassword(userId, user.passwordHash(), encoder.encode(newPassword)))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "账号或密码已变化，请重新登录后重试");
    }

    public void deactivateSelf(long userId, DeactivateRequest request) {
        String password = request == null || request.password() == null ? "" : request.password();
        if (password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入有效的当前密码");
        UserAuth user = users.findByIdForAuth(userId);
        if (user == null || user.deleted() != 0 || user.status() != 1)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号已失效，请重新登录");
        if (!encoder.matches(password, user.passwordHash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前密码错误");
        if (!users.deactivateSelf(userId, user.passwordHash()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "账号或密码已变化，请重新登录后重试");
    }

    public void deactivateOrdinaryUser(AuthUserInfo actor, long userId) {
        if (!"ADMIN".equals(actor.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可注销普通用户");
        if (userId <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户 ID 必须为正数");
        UserAuth target = users.findByIdForAuth(userId);
        if (target == null || target.deleted() != 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在或已注销");
        if (!"USER".equals(target.role()) || actor.id() == userId)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "此入口仅可注销普通用户；注销自己请使用个人中心");
        if (!users.deactivateOrdinaryUser(userId))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "账号状态或角色已变化，请刷新后重试");
    }

    private void validatePassword(String password) {
        if (password.isBlank() || password.length() < 6 || password.length() > 64)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码需为 6–64 位，不能全部为空白");
        if (password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码 UTF-8 编码不能超过 72 字节");
    }

    // Bind sessions to the current password without exposing the BCrypt hash or changing the schema.
    private String credentialTag(UserAuth user) {
        byte[] value = ("password:" + user.id() + ":" + user.passwordHash()).getBytes(StandardCharsets.UTF_8);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(algorithm.sign(value));
    }
}
