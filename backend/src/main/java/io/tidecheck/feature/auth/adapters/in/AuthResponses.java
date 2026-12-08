package io.tidecheck.feature.auth.adapters.in;

import io.tidecheck.feature.auth.domain.Rejected;
import io.tidecheck.feature.auth.application.UserService;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Map;

/** Maps domain rejections to the JSON error contract shared by the auth endpoints. */
public final class AuthResponses {

    private AuthResponses() {
    }

    static Response reject(Rejected rejection) {
        Response.Status status = switch (rejection.kind()) {
            case NOT_FOUND -> Response.Status.NOT_FOUND;
            case CONFLICT -> Response.Status.CONFLICT;
            case POLICY -> Response.Status.BAD_REQUEST;
            case INVALID -> Response.Status.UNAUTHORIZED;
        };
        return Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", rejection.getMessage()))
                .build();
    }

    public static Response forbidden() {
        return Response.status(Response.Status.FORBIDDEN)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", "forbidden"))
                .build();
    }

    public static Response unauthorized() {
        return Response.status(Response.Status.UNAUTHORIZED)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(Map.of("error", "unauthorized"))
                .build();
    }
}
