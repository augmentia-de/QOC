package de.augmentia.qoc.team.api;

/**
 * Typed team failures. The HTTP layer maps them to status codes; the workflow
 * node layer maps them to {@code GlobalStatus}/{@code ErrorCode}.
 */
public sealed class TeamError extends RuntimeException
        permits TeamError.NotFound, TeamError.Forbidden, TeamError.Conflict,
        TeamError.Invalid, TeamError.PolicyDenied, TeamError.Disabled {

    public TeamError(String message) {
        super(message);
    }

    public static final class NotFound extends TeamError {
        public NotFound(String what) {
            super(what + " not found");
        }
    }

    public static final class Forbidden extends TeamError {
        public Forbidden(String why) {
            super(why);
        }
    }

    public static final class Conflict extends TeamError {
        public Conflict(String why) {
            super(why);
        }
    }

    public static final class Invalid extends TeamError {
        public Invalid(String why) {
            super(why);
        }
    }

    public static final class PolicyDenied extends TeamError {
        public PolicyDenied(String why) {
            super(why);
        }
    }

    public static final class Disabled extends TeamError {
        public Disabled() {
            super("teams are turned off on this server");
        }
    }
}
