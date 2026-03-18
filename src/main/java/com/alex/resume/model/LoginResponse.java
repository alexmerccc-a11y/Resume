package com.alex.resume.model;

public record LoginResponse(String token, AuthenticatedUser user) {
}
