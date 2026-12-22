package com.Orka.authorization;

public class AuthorizationException extends RuntimeException {

    public enum Reason { NOT_FOUND, FORBIDDEN }

    private final Reason reason;

    public AuthorizationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public static AuthorizationException notFound(ResourceRef resource) {
        return new AuthorizationException(Reason.NOT_FOUND, name(resource) + " not found");
    }

    public static AuthorizationException forbidden(Action action, ResourceRef resource) {
        return new AuthorizationException(Reason.FORBIDDEN, "you may not " + switch (action) {
            case VIEW -> "see";
            case START_RUN -> "start";
            case PROVIDE_INPUT -> "answer";
            case MANAGE_ACCESS -> "manage";
        } + " this " + name(resource));
    }

    /** These messages reach people. */
    private static String name(ResourceRef resource) {
        return resource.type().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    public Reason reason() {
        return reason;
    }

    public int statusCode() {
        return reason == Reason.NOT_FOUND ? 404 : 403;
    }
}
