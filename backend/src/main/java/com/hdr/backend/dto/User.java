package com.hdr.backend.dto;

public record User(long id, String username, String nickname, String role, int status, String createdAt) {}
