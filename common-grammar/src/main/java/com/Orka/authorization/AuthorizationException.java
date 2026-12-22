package com.Orka.authorization;

public class AuthorizationException extends RuntimeException {

    public enum Reason { NOT_FOUND, FORBIDDEN }

    private final Reason reason;

    public AuthorizationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public static AuthorizationException notFound(ResourceRef resource) {
        return new AuthorizationException(Reason.NOT_FOUND, resource.type() + " not found");
    }

    public static AuthorizationException forbidden(Action action, ResourceRef resource) {
        return new AuthorizationException(Reason.FORBIDDEN, "not allowed to " + action + " on " + resource.type());
    }

    public Reason reason() {
        return reason;
    }

    public int statusCode() {
        return reason == Reason.NOT_FOUND ? 404 : 403;
    }
}
