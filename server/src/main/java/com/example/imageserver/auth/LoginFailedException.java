package com.example.imageserver.auth;

/** Wrong username or password on POST /api/auth/login; rendered as 401 "Login failed". */
public class LoginFailedException extends RuntimeException {

    public LoginFailedException() {
        super("Invalid username or password.");
    }
}
