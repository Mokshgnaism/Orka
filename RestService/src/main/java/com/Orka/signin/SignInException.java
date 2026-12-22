package com.Orka.signin;

import org.springframework.http.HttpStatus;

/** A sign-in step that cannot go on. The message is shown to the person as it is. */
public class SignInException extends RuntimeException {
    private final HttpStatus status;

    public SignInException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
